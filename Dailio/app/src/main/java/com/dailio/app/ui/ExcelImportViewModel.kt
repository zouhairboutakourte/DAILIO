package com.dailio.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dailio.app.data.UniversalImportService
import com.dailio.core.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest

/** R1 import screen state (ViewModel + StateFlow; every heavy step runs on Dispatchers.IO). */
data class ImportUiState(
    val busy: Boolean = false,
    val status: String = "",
    val fileName: String = "",
    val fileSha: String = "",
    val alreadyImported: Boolean = false,
    val book: XlsxBook? = null,
    val csvSheet: XlsxSheet? = null,
    val candidates: List<SheetCandidate> = emptyList(),
    val picked: SheetCandidate? = null,
    val currencyCode: String = "",
    val periodRule: PeriodRule = PeriodRule.CalendarMonth,
    val plan: UniversalImportService.UniversalPlan? = null,
    val approved: Boolean = false,
    val destinations: Map<Int, ImportDestination> = emptyMap(),
    val msg: String = "",
    val batches: List<UniversalImportService.BatchInfo> = emptyList(),
    val legacyBatches: List<UniversalImportService.LegacyBatchInfo> = emptyList(),
    val kindOverrides: Map<Int, TxKind> = emptyMap(),
)

private sealed class LoadResult
private data class CsvLoad(val sha: String, val sheet: XlsxSheet, val cands: List<SheetCandidate>) : LoadResult()
private data class XlsxLoad(val sha: String, val book: XlsxBook, val cands: List<SheetCandidate>) : LoadResult()

class ExcelImportViewModel(private val testScope: kotlinx.coroutines.CoroutineScope? = null) : ViewModel() {
    private val scope get() = testScope ?: viewModelScope
    private val _state = MutableStateFlow(ImportUiState())
    val state: StateFlow<ImportUiState> = _state
    private var job: Job? = null

    private fun set(f: (ImportUiState) -> ImportUiState) { _state.value = f(_state.value) }

    fun cancel() { job?.cancel(); set { it.copy(busy = false, status = "cancelled") } }

    fun refreshBatches(svc: UniversalImportService) = set { it.copy(batches = svc.batches(), legacyBatches = svc.legacyBatches()) }

    /** Reads + parses the picked document off the main thread (xlsx or csv). */
    fun load(svc: UniversalImportService, resolver: (String) -> ByteArray?, uriText: String, displayName: String) {
        job?.cancel()
        val keepBatches = _state.value.batches
        val keepLegacy = _state.value.legacyBatches
        set { ImportUiState(busy = true, status = "reading", fileName = displayName, batches = keepBatches, legacyBatches = keepLegacy,
            currencyCode = _state.value.currencyCode, periodRule = _state.value.periodRule) }
        job = scope.launch {
            val r = withContext(Dispatchers.IO) {
                try {
                    val bytes = resolver(uriText) ?: throw IllegalArgumentException("cannot open")
                    if (bytes.size > 12 * 1024 * 1024) throw XlsxException("12 MB maximum")
                    val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
                    val lower = displayName.lowercase()
                    when {
                        lower.endsWith(".csv") || lower.endsWith(".txt") -> {
                            val decoded = ImportCsv.decode(bytes)
                            val delimiter = ImportCsv.detectDelimiter(decoded.text)
                            val rows = ImportCsv.parseRows(decoded.text, delimiter).map { cells -> cells.map { XlsxCell(it) } }
                            val sheet = XlsxSheet("csv", rows)
                            CsvLoad(sha, sheet, UniversalImport.candidates(XlsxBook(listOf(sheet))))
                        }
                        else -> {
                            val book = XlsxRead.read(bytes)
                            XlsxLoad(sha, book, UniversalImport.candidates(book))
                        }
                    }
                } catch (e: Throwable) { if (e is CancellationException) throw e; null }
            }
            when (r) {
                null -> set { it.copy(busy = false, status = "failed") }
                is CsvLoad -> set { it.copy(busy = false, status = "ok", fileSha = r.sha, csvSheet = r.sheet,
                    candidates = r.cands, picked = r.cands.firstOrNull(), alreadyImported = svc.alreadyImported(r.sha), plan = null, msg = "") }
                is XlsxLoad -> set { it.copy(busy = false, status = "ok", fileSha = r.sha, book = r.book,
                    candidates = r.cands, picked = r.cands.firstOrNull(), alreadyImported = svc.alreadyImported(r.sha), plan = null, msg = "") }
            }
        }
    }

    fun pick(c: SheetCandidate) = set { it.copy(picked = c, plan = null, destinations = emptyMap(), msg = "") }
    fun setCurrency(code: String) = set { it.copy(currencyCode = code, plan = null, destinations = emptyMap()) }
    fun setPeriod(rule: PeriodRule) = set { it.copy(periodRule = rule, plan = null, destinations = emptyMap()) }
    fun setApproved(b: Boolean) = set { it.copy(approved = b) }

    /** The user's explicit per-row destination pick (or Skip). Suggestions only pre-fill; confirm writes what is shown. */
    fun setDestination(line: Int, dest: ImportDestination) = set { it.copy(destinations = it.destinations + (line to dest)) }

    /** Preview (writes nothing). */
    fun preview(svc: UniversalImportService, currency: Currency) {
        val s = _state.value
        val c = s.picked ?: return
        val sheet = s.csvSheet ?: s.book?.sheets?.firstOrNull { it.name == c.sheet } ?: return
        job?.cancel()
        set { it.copy(busy = true, msg = "") }
        job = scope.launch {
            val r = withContext(Dispatchers.IO) {
                try {
                    val parsed = UniversalImport.parseSheet(sheet, c, currency)
                    svc.plan(parsed, currency, _state.value.periodRule, _state.value.kindOverrides)
                } catch (e: Throwable) { if (e is CancellationException) throw e; null }
            }
            if (r == null) set { it.copy(busy = false, msg = "preview failed") }
            else set { it.copy(busy = false, plan = r, approved = false, destinations = r.suggestions) }
        }
    }

    fun confirm(svc: UniversalImportService) {
        val s = _state.value
        val p = s.plan ?: return
        job?.cancel()
        set { it.copy(busy = true) }
        job = scope.launch {
            val r = withContext(Dispatchers.IO) {
                try {
                    svc.confirm(p, s.fileName, s.fileSha, if (s.approved) p.unknownCategories else emptySet(), s.destinations)
                } catch (e: Throwable) { if (e is CancellationException) throw e; null }
            }
            if (r == null) set { it.copy(busy = false, msg = "import refused") }
            else set { it.copy(busy = false, plan = null, book = null, csvSheet = null, candidates = emptyList(), picked = null,
                fileName = "", fileSha = "", msg = "done", batches = svc.batches(), legacyBatches = svc.legacyBatches(),
                destinations = emptyMap(), kindOverrides = emptyMap()) }
        }
    }

    fun undo(svc: UniversalImportService, id: String, onDone: (String) -> Unit) {
        job = scope.launch {
            val r = withContext(Dispatchers.IO) {
                try { svc.undo(id); "done" } catch (e: Throwable) { if (e is CancellationException) throw e; e.message ?: "undo refused" }
            }
            set { it.copy(batches = svc.batches(), legacyBatches = svc.legacyBatches()) }
            onDone(r)
        }
    }

    /** Review of UNKNOWN-kind rows: explicit per-row or bulk kind assignment (never a guess by the
     *  engine), then a re-plan runs them through the normal dedupe + confirm path. */
    fun setKindOverride(svc: UniversalImportService, line: Int, kind: TxKind) {
        set { it.copy(kindOverrides = it.kindOverrides + (line to kind)) }
        replan(svc)
    }

    fun setAllKinds(svc: UniversalImportService, kind: TxKind) {
        val p = _state.value.plan ?: return
        val m = p.parsed.rows.filter { it.state == ImportState.UNKNOWN }.associate { it.line to kind }
        set { it.copy(kindOverrides = it.kindOverrides + m) }
        replan(svc)
    }

    private fun replan(svc: UniversalImportService) {
        val s = _state.value; val p = s.plan ?: return
        val cur = Currencies.find(s.currencyCode) ?: return
        job?.cancel()
        set { it.copy(busy = true) }
        job = scope.launch {
            val r = withContext(Dispatchers.IO) {
                try { svc.plan(p.parsed, cur, s.periodRule, s.kindOverrides) } catch (e: Throwable) { if (e is CancellationException) throw e; null }
            }
            if (r != null) set { it.copy(busy = false, plan = r, destinations = r.suggestions + it.destinations) }
            else set { it.copy(busy = false) }
        }
    }

    /** Same one-tap removal for a pre-R1 import (its undo payload lives in the setting table). */
    fun undoLegacy(svc: UniversalImportService, id: String, onDone: (String) -> Unit) {
        job = scope.launch {
            val r = withContext(Dispatchers.IO) {
                try { svc.undoLegacy(id); "done" } catch (e: Throwable) { if (e is CancellationException) throw e; e.message ?: "undo refused" }
            }
            set { it.copy(batches = svc.batches(), legacyBatches = svc.legacyBatches()) }
            onDone(r)
        }
    }
}
