package com.dailio.core

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.sql.Connection
import java.sql.DriverManager

class JdbcPort(private val c: Connection) : SqlPort {
    override fun query(sql: String, args: List<Any?>): List<List<Any?>> = c.prepareStatement(sql).use { ps ->
        args.forEachIndexed { i, a -> ps.setObject(i + 1, a) }
        ps.executeQuery().use { rs -> val n = rs.metaData.columnCount; val out = ArrayList<List<Any?>>()
            while (rs.next()) out += (1..n).map { k -> when (val v = rs.getObject(k)) { null -> null; is Number -> v.toLong(); else -> v.toString() } }; out }
    }
    override fun exec(sql: String, args: List<Any?>) { c.prepareStatement(sql).use { ps -> args.forEachIndexed { i, a -> ps.setObject(i + 1, a) }; ps.executeUpdate() } }
    override fun <T> inTransaction(block: () -> T): T { val a = c.autoCommit; c.autoCommit = false
        try { val r = block(); c.commit(); return r } catch (e: Throwable) { c.rollback(); throw e } finally { c.autoCommit = a } }
}

class BackupTest {
    private fun freshDb(): Connection {
        val c = DriverManager.getConnection("jdbc:sqlite::memory:")
        c.createStatement().use { it.execute("PRAGMA foreign_keys=ON") }
        for (v in listOf(LedgerSchema.LEGACY_V1, LedgerSchema.V2, LedgerSchema.V3, LedgerSchema.V4, LedgerSchema.V5, LedgerSchema.V6)) LedgerSchema.applyAtomically(c, v)
        return c
    }
    private fun seed(c: Connection) {
        val p = JdbcPort(c)
        for (i in 1..30) p.exec("INSERT INTO transactions(description, amount_minor, type, category, occurred_at) VALUES(?,?,?,?,?)", listOf("tx \"$i\" é ع\n", i * 111L, if (i % 4 == 0) "INCOME" else "EXPENSE", "Alimentation", 1700000000L + i))
        p.exec("INSERT INTO setting(key,value) VALUES('profile.currency','JPY')")
        p.exec("INSERT INTO category(id,name,kind,is_default) VALUES('alimentation','Alimentation','NORMAL',1)")
        p.exec("INSERT INTO period_cap(period_id,category_id,cap_minor) VALUES('2026-12','alimentation',50000)")
        p.exec("INSERT INTO debt(creditor,original_minor,created_on,sort_order) VALUES('Ali',100000,'2026-11-01',0)")
        p.exec("INSERT INTO debt_payment(debt_id,amount_minor,paid_on,note) VALUES(1,2500,'2026-11-05','x')")
        p.exec("INSERT INTO fx_rate(from_code,to_code,rate,as_of) VALUES('USD','MAD','9.95','2026-11-01')")
        p.exec("INSERT INTO money_currency(source,row_id,currency,decimals) VALUES('transactions',1,'JPY',0)")
        p.exec("INSERT INTO task(title,due_on,created_on) VALUES('t',NULL,'2026-11-01')")
    }

    @Test fun roundTripIsExact() {
        val a = freshDb(); seed(a)
        val text = Backup.export(JdbcPort(a), "2026-11-30T01:00:00")
        val doc = Backup.parse(text)
        assertEquals(30, doc.count("transactions")); assertEquals(1, doc.count("debt_payment"))
        val b = freshDb()
        JdbcPort(b).exec("INSERT INTO setting(key,value) VALUES('profile.language','fr')") // first-start row is allowed and replaced
        Backup.restore(JdbcPort(b), doc)
        assertEquals(text, Backup.export(JdbcPort(b), "2026-11-30T01:00:00"))
        assertEquals("JPY", JdbcPort(b).query("SELECT value FROM setting WHERE key='profile.currency'")[0][0])
        assertEquals(0, JdbcPort(b).query("SELECT 1 FROM setting WHERE key='profile.language'").size)
    }
    @Test fun restoreRefusesNonEmptyDatabaseAndChangesNothing() {
        val a = freshDb(); seed(a); val doc = Backup.parse(Backup.export(JdbcPort(a), "t"))
        val b = freshDb(); JdbcPort(b).exec("INSERT INTO transactions(description, amount_minor, type, category, occurred_at) VALUES('keep',5,'EXPENSE','x',1)")
        val before = Backup.export(JdbcPort(b), "t")
        val e = assertThrows(BackupException::class.java) { Backup.restore(JdbcPort(b), doc) }
        assertTrue(e.message!!.contains("not empty")); assertEquals(before, Backup.export(JdbcPort(b), "t"))
    }
    @Test fun damagedOrEditedFilesAreRejected() {
        val a = freshDb(); seed(a); val text = Backup.export(JdbcPort(a), "t")
        assertThrows(BackupException::class.java) { Backup.parse(text.replace("\"Ali\"", "\"Eve\"")) }
        assertThrows(BackupException::class.java) { Backup.parse(text.dropLast(5)) }
        assertThrows(BackupException::class.java) { Backup.parse("") }
        assertThrows(BackupException::class.java) { Backup.parse("{}") }
        assertThrows(BackupException::class.java) { Backup.parse(text.replace("\"schema\":" + Backup.SCHEMA, "\"schema\":99")) }
        assertThrows(BackupException::class.java) { Backup.parse(text.replace("\"name\":\"debt\"", "\"name\":\"sqlite_master\"")) }
        assertThrows(BackupException::class.java) { Backup.parse(text + "x") }
        assertThrows(BackupException::class.java) { Backup.parse(text.replace("\"format\":\"dailio-backup\"", "\"format\":\"other\"")) }
    }
    @Test fun failedRestoreRollsBack() {
        val a = freshDb(); seed(a); val doc = Backup.parse(Backup.export(JdbcPort(a), "t"))
        val bad = doc.copy(tables = doc.tables.map { if (it.name == "debt_payment") it.copy(rows = listOf(listOf<Any?>(1L, 999L, 5L, "x", "x"))) else it })
        val b = freshDb()
        assertThrows(Exception::class.java) { Backup.restore(JdbcPort(b), bad) }
        assertTrue(Backup.existingCounts(JdbcPort(b)).filterKeys { it != "setting" }.isEmpty())
    }
    @Test fun emptyDatabaseBacksUpAndRestores() {
        val a = freshDb(); val doc = Backup.parse(Backup.export(JdbcPort(a), "t"))
        val b = freshDb(); Backup.restore(JdbcPort(b), doc); assertTrue(Backup.existingCounts(JdbcPort(b)).isEmpty())
    }
    @Test fun oldTransactionsTableIsOnlyReadNeverAltered() {
        val a = freshDb(); seed(a)
        val ddl = { JdbcPort(a).query("SELECT sql FROM sqlite_master WHERE name='transactions'")[0][0] }
        val before = ddl(); Backup.export(JdbcPort(a), "t"); assertEquals(before, ddl())
    }
}
