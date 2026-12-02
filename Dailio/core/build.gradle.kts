plugins { id("org.jetbrains.kotlin.jvm") }
dependencies {
    testImplementation(platform("org.junit:junit-bom:5.10.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("org.xerial:sqlite-jdbc:3.46.1.0")
    testRuntimeOnly("org.slf4j:slf4j-api:1.7.36")
}
tasks.test { useJUnitPlatform(); testLogging { events("passed", "failed") } }
