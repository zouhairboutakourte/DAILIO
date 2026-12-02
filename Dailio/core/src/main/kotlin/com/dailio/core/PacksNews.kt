package com.dailio.core

/** UI strings for one feature group. Same keys in all six languages (a test enforces it). */
object PacksNews {
    val ALL: Map<String, Map<String, String>> = mapOf(
        "en" to mapOf(
            "tab.news" to "News",
            "news.title" to "News (optional)",
            "news.toggle" to "Show the News tab",
            "news.explain" to "Off by default. In this version it uses no internet and no outside service, and it never touches your data.",
            "news.screen" to "No news source is connected in this version. This tab is a placeholder for a later version and does nothing now.",
        ),
        "fr" to mapOf(
            "tab.news" to "Actualités",
            "news.title" to "Actualités (optionnel)",
            "news.toggle" to "Afficher l'onglet Actualités",
            "news.explain" to "Désactivé par défaut. Dans cette version : aucun internet, aucun service externe, vos données ne sont jamais touchées.",
            "news.screen" to "Aucune source d'actualités n'est connectée dans cette version. Cet onglet est un emplacement pour une version future et ne fait rien pour l'instant.",
        ),
        "es" to mapOf(
            "tab.news" to "Noticias",
            "news.title" to "Noticias (opcional)",
            "news.toggle" to "Mostrar la pestaña Noticias",
            "news.explain" to "Desactivado por defecto. En esta versión no usa internet ni servicios externos, y nunca toca tus datos.",
            "news.screen" to "No hay ninguna fuente de noticias conectada en esta versión. Esta pestaña es un marcador para una versión futura y ahora no hace nada.",
        ),
        "ar" to mapOf(
            "tab.news" to "الأخبار",
            "news.title" to "الأخبار (اختياري)",
            "news.toggle" to "إظهار تبويب الأخبار",
            "news.explain" to "معطل افتراضياً. في هذه النسخة لا يستخدم الإنترنت ولا أي خدمة خارجية، ولا يلمس بياناتك أبداً.",
            "news.screen" to "لا يوجد مصدر أخبار متصل في هذه النسخة. هذا التبويب مكان محجوز لنسخة لاحقة ولا يفعل شيئاً الآن.",
        ),
        "ary" to mapOf(
            "tab.news" to "الأخبار",
            "news.title" to "الأخبار (اختياري)",
            "news.toggle" to "بين تبويب الأخبار",
            "news.explain" to "موقف فالبداية. فهاد النسخة ما كيستعمل لا internet لا خدمة برانية، وعمرو كيلمس الداتا ديالك.",
            "news.screen" to "ما كاين حتى مصدر أخبار مربوط فهاد النسخة. هاد التبويب غير بلاصة محجوزة لنسخة من بعد وما كيدير والو دابا.",
        ),
        "ary-Latn" to mapOf(
            "tab.news" to "Lakhbar",
            "news.title" to "Lakhbar (ikhtiyari)",
            "news.toggle" to "Bayyen tab dyal lakhbar",
            "news.explain" to "Mwa99af f lbidaya. F had nsskha ma kayst3mel la internet la khidma barraniya, w 3mro kaylmes data dyalk.",
            "news.screen" to "Ma kayn hta masdar lakhbar mrbout f had nsskha. Had tab ghir blasa m7jouza l nsskha mn b3d w ma kaydir walo daba.",
        ),
    )
}
