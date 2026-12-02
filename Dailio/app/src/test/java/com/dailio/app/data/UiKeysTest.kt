package com.dailio.app.data

import com.dailio.core.Languages
import com.dailio.core.LanguagePacks
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Every Ui.t("key") used in the screens must exist in all six languages, and every language file must keep the placeholders of English. */
class UiKeysTest {
    private val srcRoot = listOf(File("src/main/java"), File("app/src/main/java")).first { it.exists() }
    private val cat = LanguagePacks.catalog()

    @Test fun everyKeyUsedInScreensExistsEverywhere() {
        val used = HashSet<String>()
        srcRoot.walkTopDown().filter { it.extension == "kt" }.forEach { f ->
            Regex("""Ui\.t\("([a-zA-Z0-9_.]+)"""").findAll(f.readText()).forEach { used += it.groupValues[1] }
        }
        assertTrue("found keys in code", used.size > 50)
        val missing = used.filter { k -> k.endsWith(".") .not() && Languages.SUPPORTED.any { l -> !cat.has(l, k) } }
        assertTrue("missing keys: $missing", missing.isEmpty())
    }

    @Test fun placeholdersMatchEnglishInAllLanguages() {
        val ph = Regex("\\{[a-z]+\\}")
        val bad = ArrayList<String>()
        for (k in LanguagePacks.ALL_KEYS.filter { key -> listOf(".zero", ".one", ".two", ".few", ".many").none { key.endsWith(it) } }) { // plural forms may omit {n} ("one item")
            val en = ph.findAll(cat.get("en", k)).map { it.value }.toSet()
            for (l in Languages.SUPPORTED) if (ph.findAll(cat.get(l, k)).map { it.value }.toSet() != en) bad += "$l:$k"
        }
        assertTrue("placeholder mismatch: $bad", bad.isEmpty())
    }

    @Test fun dynamicStatusKeysExist() {
        for (s in listOf("NO_CAP", "OK", "ATTENTION", "EXCEEDED")) for (l in Languages.SUPPORTED) assertTrue("$l:$s", cat.has(l, "budget.status.$s"))
    }
}
