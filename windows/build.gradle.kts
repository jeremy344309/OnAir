import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import javax.xml.parsers.DocumentBuilderFactory

// OnAir for Windows 10 and 11. It is made from the phone app's own sources (../app), a layer that stands in for the
// small part of Android they use (src/compat), and what a computer does differently (src/main).
plugins {
    kotlin("jvm") version "2.4.20"
    kotlin("plugin.compose") version "2.4.20"
    kotlin("plugin.serialization") version "2.4.20"
    id("org.jetbrains.compose") version "1.13.0"
}

/** What of Java goes along; the tests run with the same. */
val parts = listOf("java.base", "java.desktop", "java.sql", "java.naming", "java.management", "java.net.http", "java.instrument", "java.prefs", "java.logging", "java.xml", "java.datatransfer", "java.security.jgss", "jdk.unsupported", "jdk.unsupported.desktop", "jdk.crypto.ec", "jdk.crypto.cryptoki", "jdk.crypto.mscapi", "jdk.charsets", "jdk.localedata", "jdk.accessibility", "jdk.zipfs", "jdk.net", "jdk.security.auth", "jdk.httpserver")
val phone = file("../app/src/main")
val versionCode = (System.getenv("VERSION_CODE") ?: "1").toInt()
val versionName = System.getenv("VERSION_NAME") ?: "2.11.0"
/** The test app: beside the real one, with names and data of its own. */
val trial = System.getenv("TRIAL") == "true"
val repo = System.getenv("GITHUB_REPOSITORY") ?: "jeremy344309/OnAir"
val leftOut = file("shared.exclude").readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }

/** The phone's sources, without the parts that are different here. */
val shared by tasks.registering(Sync::class) {
    from(phone.resolve("java")) { exclude(leftOut.map { "com/israeliradio/app/$it" }) }
    // Lists, rows and sheets that suit a mouse and a large window (see desk/Desk.kt).
    val own = listOf("foundation.lazy.LazyColumn", "foundation.lazy.LazyRow", "foundation.lazy.grid.LazyVerticalGrid", "material3.ModalBottomSheet", "material3.Text", "material3.AlertDialog", "ui.window.Dialog", "material3.OutlinedTextField", "foundation.combinedClickable", "foundation.verticalScroll", "foundation.horizontalScroll").map { Regex("androidx\\.compose\\." + it.replace(".", "\\.") + "\\b") to "com.israeliradio.app.desk." + it.substringAfterLast('.') }
    inputs.property("own", own.toString())
    filter { line -> if ("androidx.compose" !in line) line else own.fold(line) { l, (a, b) -> a.replace(l, b) } }
    into(layout.buildDirectory.dir("shared"))
}

/** The phone's words, drawings and typefaces in a form an ordinary program can read, with a number for each. */
val words by tasks.registering {
    val res = phone.resolve("res"); val more = file("res"); val code = layout.buildDirectory.dir("words/code"); val data = layout.buildDirectory.dir("words/data")
    inputs.dir(res); inputs.dir(more); inputs.property("version", "$versionName/$versionCode/$repo/$trial"); outputs.dir(code); outputs.dir(data)
    doLast {
        fun plain(raw: String): String {
            var s = raw.trim().replace(Regex("\\s*\\n\\s*"), " "); if (s.length > 1 && s.startsWith("\"") && s.endsWith("\"")) s = s.substring(1, s.length - 1)
            val b = StringBuilder(); var i = 0
            while (i < s.length) { val c = s[i]; if (c == '\\' && i + 1 < s.length) { when (val n = s[i + 1]) { 'n' -> b.append("\\n"); 't' -> b.append(' '); 'u' -> { b.append(s.substring(i + 2, i + 6).toInt(16).toChar()); i += 4 }; else -> b.append(n) }; i += 2 } else { b.append(if (c == '\t') ' ' else c); i++ } }
            return b.toString()
        }
        class Lang(val strings: LinkedHashMap<String, String> = LinkedHashMap(), val plurals: LinkedHashMap<String, String> = LinkedHashMap())
        fun read(dir: String) = Lang().also { l -> (res.resolve(dir).listFiles().orEmpty().filter { it.extension == "xml" }.sorted() + more.resolve(dir).listFiles().orEmpty()).forEach { f ->
            val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f).documentElement
            for (k in 0 until root.childNodes.length) { val e = root.childNodes.item(k) as? org.w3c.dom.Element ?: continue; val name = e.getAttribute("name")
                if (e.tagName == "string") l.strings[name] = plain(e.textContent)
                if (e.tagName == "plurals") { val q = HashMap<String, String>(); for (j in 0 until e.childNodes.length) (e.childNodes.item(j) as? org.w3c.dom.Element)?.let { q[it.getAttribute("quantity")] = plain(it.textContent) }; l.plurals[name] = listOf(q["one"].orEmpty(), q["two"].orEmpty(), q["other"].orEmpty()).joinToString("\u0001") } } } }
        val en = read("values"); val he = read("values-iw"); val d = data.get().asFile.resolve("res"); d.deleteRecursively(); d.mkdirs()
        val ids = LinkedHashMap<String, Int>(); var next = 0x7f010000; fun id(k: String) = ids.getOrPut(k) { next++ }
        val texts = en.strings.keys.map { "string/$it" } + en.plurals.keys.map { "plurals/$it" }; texts.forEach { id(it) }
        fun table(l: Lang) = (l.strings.map { (k, v) -> "string/$k" to v } + l.plurals.map { (k, v) -> "plurals/$k" to v }).filter { it.first in ids }.joinToString("\n") { "${ids[it.first]}\t${it.second}" }
        d.resolve("strings_en.tsv").writeText(table(en)); d.resolve("strings_iw.tsv").writeText(table(he))
        val files = ArrayList<String>()
        for (dir in listOf("drawable", "drawable-nodpi", "font")) (res.resolve(dir).listFiles().orEmpty().sorted() + more.resolve(dir).listFiles().orEmpty()).forEach { f -> val key = "${dir.substringBefore('-')}/${f.nameWithoutExtension}"; val n = id(key); val to = "${dir.substringBefore('-')}/${f.name}"; d.resolve(to).also { it.parentFile.mkdirs(); f.copyTo(it, true) }; files += "$n\t$key\t$to" }
        d.resolve("files.tsv").writeText(files.joinToString("\n"))
        val c = code.get().asFile.resolve("com/israeliradio/app"); c.mkdirs()
        c.resolve("R.kt").writeText("package com.israeliradio.app\n\nobject R {\n" + ids.entries.groupBy { it.key.substringBefore('/') }.entries.joinToString("\n") { (t, l) -> "    object $t {\n" + l.joinToString("\n") { "        const val ${it.key.substringAfter('/')} = ${it.value}" } + "\n    }" } + "\n}\n")
        c.resolve("BuildConfig.kt").writeText("package com.israeliradio.app\n\nobject BuildConfig { const val DEBUG = false; const val VERSION_NAME = \"$versionName\"; const val VERSION_CODE = $versionCode; const val TRIAL = $trial; const val GITHUB_REPO = \"$repo\"; const val PROJECT_URL = \"https://github.com/$repo\" }\n")
    }
}
/** The phone's data that is read from inside the program; the networks lie beside it as files. */
val data by tasks.registering(Sync::class) { from(phone.resolve("assets")) { exclude("models/**", "map/**"); into("assets") }; from(phone.resolve("assets/models")) { include("*.json", "*.txt"); into("assets/models") }; into(layout.buildDirectory.dir("data")) }

sourceSets { main {
    java.srcDirs("src/compat/java", shared); kotlin.srcDirs("src/compat/kotlin", "src/main/kotlin", shared, words.map { layout.buildDirectory.dir("words/code") })
    resources.srcDirs(words.map { layout.buildDirectory.dir("words/data") }, data)
} }
// Tries the whole app out on a real desktop (never part of the app).
val testSite by tasks.registering(Sync::class) { from("../app/src/androidTest/java") { include("**/TestTv.kt") }; into(layout.buildDirectory.dir("testsite")) }
val check by sourceSets.creating { kotlin.srcDirs("src/check/kotlin", testSite); compileClasspath += sourceSets.main.get().output; runtimeClasspath += sourceSets.main.get().output }
configurations["checkImplementation"].extendsFrom(configurations["implementation"]); configurations["checkRuntimeOnly"].extendsFrom(configurations["runtimeOnly"])
kotlin.target.compilations.getByName("check").associateWith(kotlin.target.compilations.getByName("main"))
tasks.register<JavaExec>("tryOut") {
    // (The tests make their sounds with the FFmpeg program, which needs its libraries beside it.)
    classpath = check.runtimeClasspath.filter { !it.name.startsWith("libraries") } + configurations["heavy"]; mainClass = "com.israeliradio.app.check.CheckMainKt"; val out = file("build/tried"); args(out.path, (findProperty("only") ?: "").toString())
    jvmArgs("-Xmx1500m", "--enable-native-access=ALL-UNNAMED", "-Dfile.encoding=UTF-8", "-Donair.dir=${file("build/appdata").path}", "-Donair.beside=${file("beside/common").path}", "-Donair.native=${file("beside/common/native").path}", "-Donair.music=${file("build/music").path}", "-Donair.moves=1")
    // (Only what the installed program has. The tests' own small server needs nothing more.)
    if (onWindows) jvmArgs("--limit-modules", (parts + "jdk.management").joinToString(","))
}
tasks.named("compileKotlin") { dependsOn(shared, words) }; tasks.named("compileJava") { dependsOn(shared, words) }; tasks.named<ProcessResources>("processResources") { dependsOn(words, data); duplicatesStrategy = DuplicatesStrategy.EXCLUDE }

kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_21 } }
java { sourceCompatibility = JavaVersion.VERSION_21; targetCompatibility = JavaVersion.VERSION_21 }

val cmp = "1.13.0"; val onWindows = System.getProperty("os.name").startsWith("Windows"); val os = if (onWindows) "windows" else "linux"
// Three libraries carry copies for every kind of computer; only the one for this kind goes along.
val heavy by configurations.creating { isTransitive = false }
val slim by tasks.registering(Jar::class) {
    archiveBaseName = "libraries"; destinationDirectory = layout.buildDirectory.dir("slim"); duplicatesStrategy = DuplicatesStrategy.EXCLUDE; from(provider { heavy.map { zipTree(it) } })
    val here = if (os == "windows") Triple("win-x64", "Windows/x86_64", "x") else Triple("linux-x64", "Linux/x86_64", "x")
    exclude { d -> val p = d.path; p.startsWith("ai/onnxruntime/native/") && p.count { it == '/' } > 3 && !p.startsWith("ai/onnxruntime/native/${here.first}/") || p.startsWith("org/sqlite/native/") && !d.isDirectory && !p.startsWith("org/sqlite/native/${here.second}/") || p.startsWith("org/bytedeco/") && p.endsWith(".exe") || p.startsWith("META-INF/") && (p.endsWith(".SF") || p.endsWith(".RSA")) || p.endsWith("module-info.class") }
}
dependencies {
    implementation("org.jetbrains.compose.desktop:desktop-jvm-$os-x64:$cmp")
    implementation("org.jetbrains.compose.foundation:foundation:$cmp"); implementation("org.jetbrains.compose.ui:ui:$cmp"); implementation("org.jetbrains.compose.animation:animation:$cmp")
    implementation("org.jetbrains.compose.material3:material3:$cmp"); implementation("org.jetbrains.compose.components:components-resources:$cmp")
    implementation("org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:2.11.0"); implementation("org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("androidx.datastore:datastore-preferences-core:1.2.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2"); implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("io.coil-kt.coil3:coil-compose:3.4.0"); implementation("io.coil-kt.coil3:coil-network-okhttp:3.4.0"); implementation("io.coil-kt.coil3:coil-svg:3.4.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0"); implementation("org.jsoup:jsoup:1.22.1")
    heavy("org.xerial:sqlite-jdbc:3.50.3.0"); compileOnly("org.xerial:sqlite-jdbc:3.50.3.0"); implementation("net.java.dev.jna:jna:5.17.0"); implementation("net.java.dev.jna:jna-platform:5.17.0")
    heavy("com.microsoft.onnxruntime:onnxruntime:1.22.0"); compileOnly("com.microsoft.onnxruntime:onnxruntime:1.22.0"); runtimeOnly(files(slim))
    implementation("org.bytedeco:javacpp:1.5.12"); implementation("org.bytedeco:ffmpeg:7.1.1-1.5.12")
    runtimeOnly("org.bytedeco:javacpp:1.5.12:$os-x86_64"); heavy("org.bytedeco:ffmpeg:7.1.1-1.5.12:$os-x86_64"); "checkRuntimeOnly"("org.bytedeco:ffmpeg:7.1.1-1.5.12:$os-x86_64"); testImplementation("org.xerial:sqlite-jdbc:3.50.3.0")
    implementation("dev.nucleusframework:nucleus.media-control:3.0.9")
    val gl = "3.3.6"; implementation("org.lwjgl:lwjgl:$gl"); implementation("org.lwjgl:lwjgl-egl:$gl"); implementation("org.lwjgl:lwjgl-opengles:$gl")
    for (m in listOf("lwjgl", "lwjgl-opengles")) runtimeOnly("org.lwjgl:$m:$gl:natives-$os")
    testImplementation("junit:junit:4.13.2"); testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
}

compose.desktop { application {
    mainClass = "com.israeliradio.app.win.MainKt"
    jvmArgs += listOf("-Xmx1500m", "-XX:+UseG1GC", "-XX:MaxGCPauseMillis=20", "--enable-native-access=ALL-UNNAMED", "-Dfile.encoding=UTF-8", "-XX:+AutoCreateSharedArchive", "-XX:SharedArchiveFile=\$APPDIR/start.jsa")
    buildTypes.release.proguard { isEnabled = false }
    nativeDistributions {
        targetFormats(TargetFormat.AppImage); packageName = "OnAir"; packageVersion = versionName; description = "OnAir"; vendor = "OnAir"
        // (What the app and its libraries use; more languages of letters and dates; reading aloud for blind people.)
        modules(*parts.toTypedArray()); appResourcesRootDir = project.layout.projectDirectory.dir("beside")
        windows { iconFile = file("src/main/icons/onair.ico"); menu = true }
    }
} }
