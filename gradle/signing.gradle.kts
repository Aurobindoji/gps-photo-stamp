import java.util.Properties
import javax.inject.Inject

/*
 * gradlew signRelease
 *
 * Builds the release APK and signs it with signing-key rotation, so that phones with a version from
 * before the key change can still update:
 *   - old key: v2 signature (Android 8 and older) and first entry of the lineage
 *   - new key: v3 signature (Android 9 and later), proven by the lineage
 *
 * Needs signing/keystore.properties, which is git-ignored, with these entries (paths relative to it):
 *   storeFile, storePassword, keyAlias, keyPassword                 the old key
 *   newStoreFile, newStorePassword, newKeyAlias, newKeyPassword     the new key
 *   lineageFile                                                     from "apksigner rotate"
 *
 * Beside the APK it puts GPSPhotoStamp-mapping.txt. Keep that file with the release: the optimizer renumbers
 * the lines of the code, and in the problem log of a user it is needed to get back to those of the source:
 *   <Android SDK>/cmdline-tools/latest/bin/retrace GPSPhotoStamp-mapping.txt log.txt
 */
abstract class SignRelease @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:InputFile abstract val unsignedApk: RegularFileProperty
    @get:InputFile abstract val signer: RegularFileProperty
    @get:Internal abstract val keys: RegularFileProperty
    @get:InputFile abstract val mapping: RegularFileProperty
    @get:OutputFile abstract val signedApk: RegularFileProperty
    @get:OutputFile abstract val keptMapping: RegularFileProperty

    @TaskAction
    fun sign() {
        val file = keys.get().asFile
        if (!file.exists()) throw GradleException("$file not found: see the comment in gradle/signing.gradle.kts")
        val p = Properties().apply { file.inputStream().use(::load) }
        fun value(name: String) = p.getProperty(name)?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw GradleException("\"$name\" is missing in $file")
        fun path(name: String) = file.parentFile.resolve(value(name)).path

        // Passwords travel through the environment: a command line could be read by other programs
        val secrets = mapOf(
            "OLD_STORE" to value("storePassword"), "OLD_KEY" to value("keyPassword"),
            "NEW_STORE" to value("newStorePassword"), "NEW_KEY" to value("newKeyPassword"),
        )
        apksigner(
            secrets, "sign",
            "--ks", path("storeFile"), "--ks-key-alias", value("keyAlias"),
            "--ks-pass", "env:OLD_STORE", "--key-pass", "env:OLD_KEY",
            "--next-signer",
            "--ks", path("newStoreFile"), "--ks-key-alias", value("newKeyAlias"),
            "--ks-pass", "env:NEW_STORE", "--key-pass", "env:NEW_KEY",
            "--lineage", path("lineageFile"), "--rotation-min-sdk-version", "28",
            "--out", signedApk.get().asFile.path, unsignedApk.get().asFile.path,
        )
        apksigner(emptyMap(), "verify", "--verbose", "--print-certs", signedApk.get().asFile.path)
        mapping.get().asFile.copyTo(keptMapping.get().asFile, overwrite = true)
        logger.lifecycle("Signed: ${signedApk.get().asFile}\nKeep with it: ${keptMapping.get().asFile}")
    }

    private fun apksigner(secrets: Map<String, String>, vararg arguments: String) {
        exec.javaexec {
            classpath(signer.get().asFile)
            mainClass.set("com.android.apksigner.ApkSignerTool")
            environment(secrets)
            args(*arguments)
        }
    }
}

val sdk: String? = System.getenv("ANDROID_HOME") ?: rootProject.file("local.properties").takeIf { it.exists() }
    ?.let { file -> Properties().apply { file.inputStream().use(::load) }.getProperty("sdk.dir") }

tasks.register<SignRelease>("signRelease") {
    group = "build"
    description = "Builds the release APK and signs it with the release keys."
    outputs.upToDateWhen { false }          // Gradle does not watch the keys and would skip this when only they changed
    dependsOn("assembleRelease")
    unsignedApk.set(layout.buildDirectory.file("outputs/apk/release/app-release-unsigned.apk"))
    mapping.set(layout.buildDirectory.file("outputs/mapping/release/mapping.txt"))
    signedApk.set(layout.buildDirectory.file("outputs/GPSPhotoStamp.apk"))
    keptMapping.set(layout.buildDirectory.file("outputs/GPSPhotoStamp-mapping.txt"))
    keys.set(rootProject.layout.projectDirectory.file("signing/keystore.properties"))
    signer.set(file("$sdk/build-tools/36.0.0/lib/apksigner.jar"))
}
