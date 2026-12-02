package com.dailio.core

/** Fields a sheet can map to. */
enum class ImportField { DATE, AMOUNT, DESCRIPTION, CATEGORY, KIND }

/** Day-first or month-first for ambiguous numeric dates (design note section 8). */
enum class DayOrder { DMY, MDY, AUTO }

/**
 * A versioned import mapping profile (design note section 3). Everything the engine knows about a
 * workbook family lives here or in the built-in defaults, never in code constants.
 */
data class ImportProfile(
    val schema: Int,
    val id: String,
    val name: String,
    val sheetHints: List<String> = emptyList(),
    val headers: Map<ImportField, List<String>> = emptyMap(),
    val incomeColumns: List<String> = emptyList(),
    val expenseColumns: List<String> = emptyList(),
    val kindKeywords: Map<TxKind, List<String>> = emptyMap(),
    val rejectKeywords: List<String> = emptyList(),
    val dateFormats: List<String> = emptyList(),
    val dayOrder: DayOrder = DayOrder.AUTO,
    val decimalSeparator: Char? = null,
    val currency: String? = null,
    val arabizi: Boolean = false,
) {
    init {
        require(schema == SCHEMA_VERSION) { "unsupported profile schema $schema" }
        require(Regex("[a-z0-9][a-z0-9\\-]*").matches(id)) { "bad profile id '$id'" }
        require(name.isNotBlank()) { "profile needs a name" }
        require(headers.keys.all { it in ImportField.entries }) { "unknown header field" }
        decimalSeparator?.let { require(it == '.' || it == ',') { "decimalSeparator must be . or ," } }
        currency?.let { Currencies.get(it) }
    }

    /** All alias lists pre-normalized for matching. */
    data class Norm(val p: ImportProfile) {
        val sheetHints = p.sheetHints.map(ImportNormalize::alias)
        val headers = p.headers.mapValues { (_, v) -> v.map(ImportNormalize::alias) }
        val income = p.incomeColumns.map(ImportNormalize::alias)
        val expense = p.expenseColumns.map(ImportNormalize::alias)
        val kind = p.kindKeywords.mapValues { (_, v) -> v.map(ImportNormalize::alias) }
        val reject = p.rejectKeywords.map(ImportNormalize::alias)
    }
    val norm get() = Norm(this)

    fun toJson(): String = MiniJson.write(linkedMapOf(
        "schema" to schema.toLong(), "id" to id, "name" to name,
        "sheetHints" to sheetHints, "incomeColumns" to incomeColumns, "expenseColumns" to expenseColumns,
        "rejectKeywords" to rejectKeywords, "dateFormats" to dateFormats,
        "headers" to headers.mapKeys { it.key.name.lowercase() },
        "kindKeywords" to kindKeywords.mapKeys { it.key.name },
        "dayOrder" to dayOrder.name,
        "decimalSeparator" to decimalSeparator?.toString(),
        "currency" to currency,
        "arabizi" to arabizi,
    ))

    companion object {
        const val SCHEMA_VERSION = 1

        fun fromJson(text: String): ImportProfile {
            val m = MiniJson.parse(text) as? Map<*, *> ?: throw IllegalArgumentException("profile must be a JSON object")
            fun str(k: String) = (m[k] as? String)?.takeIf { it.isNotBlank() }
            fun strList(k: String) = (m[k] as? List<*>)?.map { it as? String ?: throw IllegalArgumentException("bad '$k' entry") } ?: emptyList()
            fun strMap(k: String) = (m[k] as? Map<*, *>)?.mapKeys { it.key.toString() }?.mapValues { (_, v) ->
                (v as? List<*>)?.map { it as? String ?: throw IllegalArgumentException("bad '$k' entry") } ?: emptyList() } ?: emptyMap()
            val schemaNum = ((m["schema"] as? Number) ?: throw IllegalArgumentException("profile needs 'schema'")).toInt()
            val hdrs = strMap("headers").mapKeys { (k, _) ->
                ImportField.entries.firstOrNull { it.name.equals(k, true) } ?: throw IllegalArgumentException("unknown header field '$k'") }
            val kinds = strMap("kindKeywords").mapKeys { (k, _) ->
                TxKind.entries.firstOrNull { it.name == k } ?: throw IllegalArgumentException("unknown kind '$k'") }
            return ImportProfile(
                schema = schemaNum,
                id = str("id") ?: throw IllegalArgumentException("profile needs 'id'"),
                name = str("name") ?: throw IllegalArgumentException("profile needs 'name'"),
                sheetHints = strList("sheetHints"),
                headers = hdrs,
                incomeColumns = strList("incomeColumns"),
                expenseColumns = strList("expenseColumns"),
                kindKeywords = kinds,
                rejectKeywords = strList("rejectKeywords"),
                dateFormats = strList("dateFormats"),
                dayOrder = DayOrder.entries.firstOrNull { it.name == str("dayOrder") } ?: DayOrder.AUTO,
                decimalSeparator = str("decimalSeparator")?.singleOrNull(),
                currency = str("currency"),
                arabizi = m["arabizi"] == true,
            )
        }

        /** Generic single-amount-column expense/income sheet in any of the 6 app languages. */
        val GENERIC_EXPENSES = ImportProfile(
            schema = SCHEMA_VERSION, id = "generic-expenses", name = "Generic expenses/income sheet",
            headers = mapOf(
                ImportField.DATE to listOf("date", "التاريخ", "fecha", "tarikh", "datum"),
                ImportField.AMOUNT to listOf("montant", "amount", "importe", "monto", "المبلغ", "مبلغ", "taman", "flous", "betrag"),
                ImportField.DESCRIPTION to listOf("description", "libellé", "libelle", "note", "descripción", "الوصف", "وصف", "wasf", "details"),
                ImportField.CATEGORY to listOf("catégorie", "categorie", "category", "categoría", "الفئة", "فئة", "sinf", "type"),
                ImportField.KIND to listOf("kind", "nature", "النوع", "sens", "direction"),
            ),
            // Order matters: specific kinds are checked before generic EXPENSE (design note section 5).
            kindKeywords = mapOf(
                TxKind.INCOME to listOf("salaire", "salary", "revenu", "revenue", "income", "راتب", "دخل", "dkhol", "vente", "sale"),
                TxKind.SAVING to listOf("épargne", "epargne", "saving", "savings", "daret", "توفير", "ادخار", "tawfir"),
                TxKind.DEBT_PAYMENT to listOf("dette", "debt", "dayn", "دين", "سداد", "remboursement"),
                TxKind.CREDIT_PAYMENT to listOf("crédit", "credit", "khlass", "خلاص", "قرض", "loan", "echeance", "échéance"),
                TxKind.EXPENSE to listOf("dépense", "depense", "expense", "masrouf", "مصروف", "achat", "شراء"),
            ),
            rejectKeywords = listOf("total", "sous-total", "sous total", "subtotal", "solde initial", "opening balance",
                "report", "carry forward", "carried forward", "balance", "المجموع", "مجموع", "رصيد افتتاحي", "الرصيد"),
        )

        /** Bank statement with separate debit/credit columns and signed conventions. */
        val GENERIC_BANK_STATEMENT = ImportProfile(
            schema = SCHEMA_VERSION, id = "generic-bank-statement", name = "Generic bank statement",
            headers = mapOf(
                ImportField.DATE to listOf("date", "date operation", "date opération", "value date", "date valeur", "التاريخ"),
                ImportField.DESCRIPTION to listOf("description", "libellé", "libelle", "narrative", "details", "البيان", "وصف"),
                ImportField.CATEGORY to listOf("category", "catégorie", "الفئة"),
            ),
            incomeColumns = listOf("credit", "crédit", "entree", "entrée", "revenu", "deposit", "دخل", "إيداع"),
            expenseColumns = listOf("debit", "débit", "sortie", "depense", "dépense", "withdrawal", "retrait", "مصروف", "سحب"),
            rejectKeywords = listOf("total", "solde", "balance", "solde initial", "opening balance", "closing balance",
                "solde final", "carry forward", "report", "المجموع", "الرصيد", "رصيد افتتاحي"),
        )

        /**
         * Shape of the Dailio personal budget workbook (owner's file). Used by fixtures and tests;
         * NEVER defaulted to at runtime — it only wins when its headers actually match.
         */
        val DAILIO_BUDGET_WORKBOOK = ImportProfile(
            schema = SCHEMA_VERSION, id = "dailio-budget-workbook", name = "Dailio budget workbook",
            sheetHints = listOf("dépenses", "depenses", "revenues", "dettes", "dette", "daret", "carnet"),
            headers = mapOf(
                ImportField.DATE to listOf("date", "mois", "التاريخ"),
                ImportField.AMOUNT to listOf("montant", "المبلغ", "amount"),
                ImportField.DESCRIPTION to listOf("description", "libellé", "وصف"),
                ImportField.CATEGORY to listOf("catégorie", "categorie", "الفئة"),
            ),
            dateFormats = listOf("MMM uuuu", "MMMM uuuu", "d/M/uuuu", "uuuu-M-d"),
            dayOrder = DayOrder.DMY,
            decimalSeparator = '.',
            currency = "MAD",
            arabizi = true,
            kindKeywords = mapOf(
                TxKind.INCOME to listOf("revenu", "salaire", "دخل"),
                TxKind.SAVING to listOf("daret", "epargne", "épargne"),
                TxKind.DEBT_PAYMENT to listOf("dette", "dayn"),
                TxKind.CREDIT_PAYMENT to listOf("crédit", "credit", "khlass", "ancien crédit", "ancien credit"),
            ),
            rejectKeywords = listOf("total", "sous-total", "solde initial", "report", "المجموع"),
        )

        fun builtIns(): List<ImportProfile> = listOf(GENERIC_BANK_STATEMENT, DAILIO_BUDGET_WORKBOOK, GENERIC_EXPENSES)
    }
}
