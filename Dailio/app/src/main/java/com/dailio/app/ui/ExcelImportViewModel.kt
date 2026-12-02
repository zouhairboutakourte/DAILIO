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
    val msg: String = "",
    val batches: List<UniversalImportService.BatchInfo> = emptyList(),
)

private sealed class LoadResult
private data class CsvLoad(val sha: String, val sheet: XlsxSheet, val cands: List<SheetCandidate>) : LoadResult()
private data class XlsxLoad(val sha: String, val book: XlsxBook, val cands: List<SheetCandidate>) : LoadResult()

class ExcelImportViewModel : ViewModel() {
    private val _state = MutableStateFlow(ImportUiState())
    val state: StateFlow<ImportUiState> = _state
    private var job: Job? = null

    private fun set(f: (ImportUiState) -> ImportUiState) { _state.value = f(_state.value) }

    fun cancel() { job?.cancel(); set { it.copy(busy = false, status = "cancelled") } }

    fun refreshBatches(svc: UniversalImportService) = set { it.copy(batches = svc.batches()) }

    /** Reads + parses the picked document off the main thread (xlsx or csv). */
    fun load(svc: UniversalImportService, resolver: (String) -> ByteArray?, uriText: String, displayName: String) {
        job?.cancel()
        val keepBatches = _state.value.batches
        set { ImportUiState(busy = true, status = "reading", fileName = displayName, batches = keepBatches) }
        job = viewModelScope.launch {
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

    fun pick(c: SheetCandidate) = set { it.copy(picked = c, plan = null, msg = "") }
    fun setCurrency(code: String) = set { it.copy(currencyCode = code, plan = null) }
    fun setPeriod(rule: PeriodRule) = set { it.copy(periodRule = rule, plan = null) }
    fun setApproved(b: Boolean) = set { it.copy(approved = b) }

    /** Preview (writes nothing). */
    fun preview(svc: UniversalImportService, currency: Currency) {
        val s = _state.value
        val c = s.picked ?: return
        val sheet = s.csvSheet ?: s.book?.sheets?.firstOrNull { it.name == c.sheet } ?: return
        job?.cancel()
        set { it.copy(busy = true, msg = "") }
        job = viewModelScope.launch {
            val r = withContext(Dispatchers.IO) {
                try {
                    val parsed = UniversalImport.parseSheet(sheet, c, currency)
                    svc.plan(parsed, currency, _state.value.periodRule)
                } catch (e: Throwable) { if (e is CancellationException) throw e; null }
            }
            if (r == null) set { it.copy(busy = false, msg = "preview failed") }
            else set { it.copy(busy = false, plan = r, approved = false) }
        }
    }

    fun confirm(svc: UniversalImportService) {
        val s = _state.value
        val p = s.plan ?: return
        job?.cancel()
        set { it.copy(busy = true) }
        job = viewModelScope.launch {
            val r = withContext(Dispatchers.IO) {
                try {
                    svc.confirm(p, s.fileName, s.fileSha, if (s.approved) p.unknownCategories else emptySet())
                } catch (e: Throwable) { if (e is CancellationException) throw e; null }
            }
            if (r == null) set { it.copy(busy = false, msg = "import refused") }
            else set { it.copy(busy = false, plan = null, book = null, csvSheet = null, candidates = emptyList(), picked = null,
                fileName = "", fileSha = "", msg = "done", batches = svc.batches()) }
        }
    }

    fun undo(svc: UniversalImportService, id: String, onDone: (String) -> Unit) {
        job = viewModelScope.launch {
            val r = withContext(Dispatchers.IO) {
                try { svc.undo(id); "done" } catch (e: Throwable) { if (e is CancellationException) throw e; e.message ?: "undo refused" }
            }
            set { it.copy(batches = svc.batches()) }
            onDone(r)
        }
    }
}
