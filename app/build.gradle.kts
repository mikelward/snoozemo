plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.aboutlibraries)
}

// Crash reporting (SPEC.md §12): Crashlytics activates per build. Both plugins
// are applied only when the untracked google-services.json is present, so a
// fresh clone, a fork, and CI all build with Crashlytics dormant and nothing
// to configure — the app's own gate then reports "unavailable" and Settings
// offers no switch over a reporter that isn't there. See docs/crashlytics.md.
val firebaseConfigFile = file("google-services.json")
val firebaseConfigured: Boolean = firebaseConfigFile.exists()
if (firebaseConfigured) {
    apply(plugin = libs.plugins.google.services.get().pluginId)
    apply(plugin = libs.plugins.firebase.crashlytics.get().pluginId)
}

// The fallback keeps a checkout with no git (a source zip, a fork's odd CI)
// building, but it must never be silent: falling back means versionCode 1, and a
// build that quietly claims version 1 is either rejected by Play or looks like a
// downgrade to a tester's device. So every path that misses the real value says
// so at warn level, naming what failed — and a **release** build refuses
// outright (`checkReleaseVersionDerivation` below): a warning in a CI log is
// not where anyone would find it, and a published fallback is either a
// rejected upload or a phantom downgrade (TODO.md, Phase 6).
fun gitOutput(vararg args: String, fallback: String): String {
    val command = "git ${args.joinToString(" ")}"
    return try {
        val execOutput = providers.exec {
            commandLine("git", *args)
            isIgnoreExitValue = true
        }
        val exitValue = execOutput.result.get().exitValue
        val output = execOutput.standardOutput.asText.get().trim()
        when {
            exitValue != 0 -> {
                logger.warn("Version derivation: `$command` exited $exitValue; using \"$fallback\".")
                fallback
            }
            output.isEmpty() -> {
                logger.warn("Version derivation: `$command` produced no output; using \"$fallback\".")
                fallback
            }
            else -> output
        }
        // Broad on purpose: this is version derivation at configuration time, and
        // no failure of it should stop the build — but none may pass unnoticed
        // either, so every one is named in the warning.
    } catch (e: Exception) {
        logger.warn("Version derivation: `$command` failed (${e.javaClass.simpleName}: ${e.message}); using \"$fallback\".")
        fallback
    }
}

// Monotonic versionCode as long as main only moves forward; Play rejects an AAB
// whose versionCode is <= the highest already uploaded. CI checks out with
// fetch-depth: 0 for exactly this reason.
//
// A shallow clone is the nastiest case and the one the error handling above
// cannot catch: `rev-list --count` *succeeds* and returns a plausible smaller
// number, so the build silently produces a non-monotonic versionCode — a
// rejected upload, or a newer tester build that looks older than one already
// installed. AGENTS.md warns about the same trap when reporting versionCodes by
// hand. So detect it explicitly rather than trusting the count.
// Why this build's version is not publishable, or empty when it is. Debug
// builds warn and carry on; the release guard below turns any entry here into
// a refusal, because each one means the versionCode is a fallback or a
// truncation rather than the count Play's monotonicity depends on.
val versionProblems = mutableListOf<String>()

// Anything but a literal "false" is a problem: "unknown" means the depth
// question went unanswered (git missing, or too old for the flag), and treating
// an unanswered question as "not shallow" is exactly the bypass the release
// guard exists to close — the count would pass as complete without anything
// having established that it is.
val shallowAnswer: String = gitOutput("rev-parse", "--is-shallow-repository", fallback = "unknown")
val isShallowClone: Boolean = shallowAnswer == "true"
if (shallowAnswer != "true" && shallowAnswer != "false") {
    versionProblems += "whether the clone is shallow could not be determined (git answered " +
        "\"$shallowAnswer\"), so the commit count cannot be trusted as complete"
}

val gitCommitCount: Int = gitOutput("rev-list", "--count", "HEAD", fallback = "").let { count ->
    val parsed = count.toIntOrNull()
    when {
        parsed == null -> {
            if (count.isNotEmpty()) {
                logger.warn("Version derivation: commit count \"$count\" is not a number; using 1.")
            }
            versionProblems += "the commit count could not be read from git, so versionCode fell back to 1"
            1
        }
        isShallowClone -> {
            logger.warn(
                "Version derivation: shallow clone — the commit count ($parsed) is truncated, so " +
                    "this build's versionCode is NOT monotonic and must not be published. " +
                    "Run `git fetch --unshallow` for a publishable build.",
            )
            versionProblems += "the clone is shallow, so the commit count ($parsed) is truncated " +
                "and the versionCode is not monotonic (run `git fetch --unshallow`)"
            parsed
        }
        else -> parsed
    }
}
val gitShortSha: String = gitOutput("rev-parse", "--short", "HEAD", fallback = "unknown").also {
    if (it == "unknown") {
        versionProblems += "the commit hash could not be read, so the versionName names no commit"
    }
}
// CI's unit test, lint and screenshot runs set -PsnoozemoFixedVersion (as
// ORG_GRADLE_PROJECT_snoozemoFixedVersion): a per-commit versionCode or versionName lands in
// the merged manifest those tasks read, so without it every commit misses the build cache
// for all of :app. Anything installed or shipped is built without it.
val fixedTestVersion: Boolean = providers.gradleProperty("snoozemoFixedVersion").isPresent

// The branch a debug build names: a pull request's head branch (its checkout is a detached
// merge commit), then the pushed ref, then git's own answer; kept short and filename-safe.
val buildBranch: String = (
    providers.environmentVariable("GITHUB_HEAD_REF").orNull?.ifEmpty { null }
        ?: providers.environmentVariable("GITHUB_REF_NAME").orNull?.ifEmpty { null }
        ?: gitOutput("rev-parse", "--abbrev-ref", "HEAD", fallback = "unknown")
    ).replace(Regex("[^A-Za-z0-9._/-]"), "-").take(30)

// The four release-keystore variables, normalized once: blank is absent. A
// secret that resolves to whitespace is a misconfigured secret, not a value,
// and every reader has to agree about that. Reading the raw string in one place
// and the trimmed one in another let a whitespace-only RELEASE_KEYSTORE_FILE
// slip past the all-or-none guard below and then attach an empty signing
// config, failing inside AGP with "Keystore file not set for signing config
// release" -- the late, unattributable failure that guard exists to prevent.
fun releaseKeystoreEnv(name: String): String? =
    providers.environmentVariable(name).orNull?.takeIf { it.isNotBlank() }

val releaseKeystorePath = releaseKeystoreEnv("RELEASE_KEYSTORE_FILE")
val releaseKeystorePassword = releaseKeystoreEnv("RELEASE_KEYSTORE_PASSWORD")
val releaseKeyAlias = releaseKeystoreEnv("RELEASE_KEY_ALIAS")
val releaseKeyPassword = releaseKeystoreEnv("RELEASE_KEY_PASSWORD")

val anyReleaseKeystoreVarSet = releaseKeystorePath != null || releaseKeystorePassword != null ||
    releaseKeyAlias != null || releaseKeyPassword != null
val releaseSigningConfigured = releaseKeystorePath != null && releaseKeystorePassword != null &&
    releaseKeyAlias != null && releaseKeyPassword != null

// The Phase 6 guard: a release variant refuses to build on an underived
// version instead of warning. Wired ahead of every `*Release` variant's build
// via its `pre<Variant>Build` anchor and nowhere else, so debug builds, tests,
// and lint on a shallow CI checkout keep working exactly as before — the
// fallback exists for them. Failing at execution time rather than
// configuration time is what keeps `./gradlew test` runnable from the same
// broken checkout the guard exists to catch.
val checkReleaseVersionDerivation = tasks.register("checkReleaseVersionDerivation") {
    description = "Fails a release build whose version was not derived from real git history."
    val problems = versionProblems.toList()
    doLast {
        if (problems.isNotEmpty()) {
            throw GradleException(
                "Refusing to build a release with an underived version: " +
                    problems.joinToString("; ") +
                    ". A fallback versionCode is either a rejected Play upload or a phantom " +
                    "downgrade on a tester's device, and a warning is not where anyone would find it.",
            )
        }
    }
}
tasks.configureEach {
    if (name.startsWith("pre") && name.endsWith("ReleaseBuild")) {
        dependsOn(checkReleaseVersionDerivation)
    }
}

// The fixed test version is a placeholder, never a release: refuse to package one with it.
// Hooked on packaging rather than preReleaseBuild, which release unit tests also depend on.
val checkReleaseNotFixedVersion = tasks.register("checkReleaseNotFixedVersion") {
    description = "Fails a release package built with -PsnoozemoFixedVersion."
    val fixed = fixedTestVersion
    doLast {
        check(!fixed) { "A release build can't be packaged with -PsnoozemoFixedVersion: its versionCode is a placeholder." }
    }
}
tasks.matching {
    it.name == "packageRelease" || it.name == "packageReleaseBundle" || it.name == "bundleRelease"
}.configureEach {
    dependsOn(checkReleaseNotFixedVersion)
}

// The other Phase 6 guard: a release build refuses on a merged manifest the
// Play declarations do not rest on (TODO.md, Phase 6; Codex, PR #102).
// `DeclaredPermissionsTest` pins the same facts, but unit tests run on the
// debug build type alone, so what it reads is `debug` — and a release
// source set, a `releaseImplementation`, or a library's manifest merged only
// into release would differ from it without any test noticing. This reads the
// artifact the release actually ships, `SingleArtifact.MERGED_MANIFEST`, and is
// wired ahead of the tasks that package it: the APK's `package<Variant>`, the
// AAB's `package<Variant>Bundle`, and both lifecycle names, so `assembleRelease`
// on a pull request and `bundleRelease` on `main` are covered alike.
//
// What it refuses is what the tests assert. The release may carry no
// ad identifier, no typed foreground-service permission beyond the one it needs
// and no unexpected `foregroundServiceType` (SPEC.md §3.3 — the type is what
// Play reviews), and must carry the background-location grant Geofencing needs
// and the `INTERNET` Crashlytics needs (SPEC.md §12). The INTERNET refusal the
// original entry listed predates Crashlytics landing.
abstract class CheckReleaseManifest : DefaultTask() {
    @get:InputFile
    abstract val manifest: RegularFileProperty

    @get:Input
    abstract val forbiddenPermissions: ListProperty<String>

    @get:Input
    abstract val forbiddenPermissionPrefixes: ListProperty<String>

    @get:Input
    abstract val requiredPermissions: ListProperty<String>

    /**
     * Names exempted from [forbiddenPermissionPrefixes] — the prefix rule with
     * a hole in it, so the build can hold exactly one member of a family it
     * otherwise refuses.
     */
    @get:Input
    abstract val permissionPrefixExemptions: ListProperty<String>

    /**
     * True where any `foregroundServiceType` is fine. False for the release,
     * which declares exactly the one typed service named below.
     * [requiredForegroundServiceTypes] is the half that carries the rule;
     * this flag only says whether it applies.
     */
    @get:Input
    abstract val allowForegroundServiceType: Property<Boolean>

    /**
     * The services that must declare a `foregroundServiceType`, and the type
     * each must declare, when [allowForegroundServiceType] is false.
     *
     * **Exact, in both directions.** An allow-list was not enough (Codex,
     * PR #230): it read an *absent* type as fine, so a release-only manifest
     * override could drop it and leave the typed `startForeground` refused and
     * the watch killable, and it read *any number* of location services as
     * fine, so a dependency could add a second one. The permission is already
     * required; requiring the type it exists for is the other half.
     */
    @get:Input
    abstract val requiredForegroundServiceTypes: MapProperty<String, String>

    @TaskAction
    fun check() {
        val file = manifest.get().asFile
        val document = javax.xml.parsers.DocumentBuilderFactory.newInstance()
            .apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(file)
        val android = "http://schemas.android.com/apk/res/android"
        fun elements(tag: String): List<org.w3c.dom.Element> {
            val nodes = document.getElementsByTagName(tag)
            return (0 until nodes.length).map { nodes.item(it) as org.w3c.dom.Element }
        }
        // The SDK-qualified forms count too: with minSdk 35 a
        // `uses-permission-sdk-23` (or its `-sdk-m` alias) is in force on
        // every supported device, so a release-only source set or dependency
        // could carry a refused permission through one (Codex, PR #189).
        val permissions = listOf("uses-permission", "uses-permission-sdk-23", "uses-permission-sdk-m")
            .flatMap { elements(it) }
            .filter { it.getAttributeNS(android, "name").isNotEmpty() }
        val declared = permissions.map { it.getAttributeNS(android, "name") }.toSet()
        // A required grant has to be in force on every device, so a cap
        // (`maxSdkVersion`) on it is a refusal, not a declaration: capped at
        // 34, `INTERNET` would leave a release whose crash reporting never
        // sends, and the guard would have passed it (Codex, PR #189). A cap
        // on a *forbidden* one changes nothing — any declaration refuses.
        val cappedTo = permissions
            .groupBy { it.getAttributeNS(android, "name") }
            .mapValues { (_, elements) ->
                elements.map { it.getAttributeNS(android, "maxSdkVersion") }.takeIf { caps -> caps.none { it.isEmpty() } }?.maxOrNull()
            }
        val problems = mutableListOf<String>()
        forbiddenPermissions.get().filter { it in declared }.forEach { problems += "declares $it" }
        val exempt = permissionPrefixExemptions.get().toSet()
        forbiddenPermissionPrefixes.get().forEach { prefix ->
            declared.filter { it.startsWith(prefix) && it !in exempt }
                .forEach { problems += "declares $it" }
        }
        requiredPermissions.get().forEach { required ->
            when {
                required !in declared -> problems += "does not declare $required"
                cappedTo[required] != null -> problems += "declares $required only up to SDK ${cappedTo[required]}"
            }
        }
        if (!allowForegroundServiceType.get()) {
            val wanted = requiredForegroundServiceTypes.get()
            val actual = document.getElementsByTagName("service").let { nodes ->
                (0 until nodes.length).map { nodes.item(it) as org.w3c.dom.Element }
            }.mapNotNull {
                val type = it.getAttributeNS(android, "foregroundServiceType")
                if (type.isEmpty()) null else it.getAttributeNS(android, "name") to type
            }.toMap()
            // Anything declared that was not asked for, by name and type — a
            // second service, or the right service with the wrong type.
            actual.filterNot { (name, type) -> wanted[name] == type }.forEach { (name, type) ->
                problems += "service $name declares foregroundServiceType=\"$type\""
            }
            // And anything asked for that is not there. Without this the guard
            // passes a release whose service lost its type, which is the
            // release where `startForeground` is refused on every snooze.
            wanted.filterNot { (name, type) -> actual[name] == type }.forEach { (name, type) ->
                problems += "does not declare foregroundServiceType=\"$type\" on $name"
            }
        }
        if (problems.isNotEmpty()) {
            throw GradleException(
                "Refusing to build a release whose merged manifest (${file.name}) " +
                    problems.joinToString("; ") +
                    ". The Play declarations rest on the manifest the release ships, and " +
                    "DeclaredPermissionsTest only ever reads the debug one (SPEC.md §3.3, §12).",
            )
        }
        logger.lifecycle("Release manifest check passed: ${declared.size} permissions, none refused.")
    }
}

val adIdPermission = "com.google.android.gms.permission.AD_ID"
val backgroundLocation = "android.permission.ACCESS_BACKGROUND_LOCATION"
val internetPermission = "android.permission.INTERNET"
val foregroundServicePermission = "android.permission.FOREGROUND_SERVICE"
val typedForegroundServicePrefix = "android.permission.FOREGROUND_SERVICE_"

/**
 * The release manifest policy, declared once and applied to both the real
 * release check and its proof: a proof that carried its own copy of the rules
 * would stay green while the variant's copy was weakened (Codex, PR #189).
 */
class ReleaseManifestRules(
    val forbidden: List<String>,
    val forbiddenPrefixes: List<String>,
    val prefixExemptions: List<String>,
    val required: List<String>,
    val allowForegroundServiceType: Boolean,
    val requiredForegroundServiceTypes: Map<String, String>,
)

// The release: nothing Play would review beyond the three grants its
// declarations rest on (SPEC.md §3.3, §12).
//
// **The foreground-service half was reversed on 2026-09-08** (maintainer). It
// read "no typed permission, no declared type at all", because the type is the
// real Play exposure and the April 2026 update named geofencing as a
// non-approved use of the location one. What changed is not the policy reading
// but the evidence: a device log showed the watch's process dying and the
// geofence exit arriving to a refused service start, so the snooze the fence
// existed to end did not end. The guard therefore moves from "none" to
// "exactly this one" — `FOREGROUND_SERVICE_LOCATION`, required rather than
// merely tolerated, and the `location` type on one service. A *second* type
// merged by a dependency still fails the release, which is the decision this
// guard exists to force.
//
// The **base** grant is required beside the typed one (Codex, PR #230), which
// is not redundant: a typed `startForeground` needs both, so a release-only
// overlay dropping `FOREGROUND_SERVICE` while leaving the location permission
// and the type intact would have every promotion refused — the exact release
// this guard exists to catch, and one `DeclaredPermissionsTest` cannot see.
// WorkManager merges it in today, but "a dependency happens to supply it" is
// not the same claim as "the release ships it".
val locationForegroundServicePermission = "android.permission.FOREGROUND_SERVICE_LOCATION"

// **And `specialUse` beside it** (maintainer, 2026-10-12): every running snooze
// holds a foreground service so the ringer can be handed back at its end, which
// Android 17 otherwise drops from the background (SPEC.md §5.9 rule 5). Required
// for the same reason the location grant is: a typed `startForeground` without
// it is refused, and that refusal is the stuck ringer this exists to prevent.
val specialUseForegroundServicePermission = "android.permission.FOREGROUND_SERVICE_SPECIAL_USE"
val releaseManifestRules = ReleaseManifestRules(
    forbidden = listOf(adIdPermission),
    forbiddenPrefixes = listOf(typedForegroundServicePrefix),
    prefixExemptions = listOf(locationForegroundServicePermission, specialUseForegroundServicePermission),
    required = listOf(
        backgroundLocation,
        internetPermission,
        foregroundServicePermission,
        locationForegroundServicePermission,
        specialUseForegroundServicePermission,
    ),
    allowForegroundServiceType = false,
    requiredForegroundServiceTypes = mapOf("app.snoozemo.snooze.SnoozeService" to "location|specialUse"),
)
fun CheckReleaseManifest.applyRules(rules: ReleaseManifestRules) {
    forbiddenPermissions.set(rules.forbidden)
    forbiddenPermissionPrefixes.set(rules.forbiddenPrefixes)
    permissionPrefixExemptions.set(rules.prefixExemptions)
    requiredPermissions.set(rules.required)
    allowForegroundServiceType.set(rules.allowForegroundServiceType)
    requiredForegroundServiceTypes.set(rules.requiredForegroundServiceTypes)
}

// A debug build names its commit and branch, so a sideloaded APK or a debug log from one says
// which build it is; the shipped release keeps its plain "<count>+<sha>".
androidComponents {
    onVariants(selector().withBuildType("debug")) { variant ->
        if (!fixedTestVersion) {
            val name = "$gitCommitCount-debug+$buildBranch@$gitShortSha"
            variant.outputs.forEach { it.versionName.set(name) }
        }
    }
}

androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        val variantName = variant.name.replaceFirstChar { it.uppercase() }
        val check = tasks.register<CheckReleaseManifest>("verify${variantName}Manifest") {
            description = "Fails a $variantName build whose merged manifest carries what the Play declarations refuse."
            manifest.set(variant.artifacts.get(com.android.build.api.artifact.SingleArtifact.MERGED_MANIFEST))
            applyRules(releaseManifestRules)
        }
        tasks.configureEach {
            if (name == "package$variantName" || name == "package${variantName}Bundle" ||
                name == "assemble$variantName" || name == "bundle$variantName"
            ) {
                dependsOn(check)
            }
        }
    }
}

// The negative half CI proves (`Verify the release manifest guard` in
// ci.yml), the way the version guard is proved against a faked shallow clone:
// the same task class under the release rules, pointed at a fixture manifest that
// carries everything those rules refuse. A guard nothing has ever seen fail is a
// guard nobody can tell from a no-op.
tasks.register<CheckReleaseManifest>("verifyReleaseManifestProof") {
    description = "Runs the release manifest rules against a fixture that must fail them."
    manifest.set(layout.projectDirectory.file("src/test/fixtures/release-manifest-refused.xml"))
    applyRules(releaseManifestRules)
}

android {
    namespace = "app.snoozemo"
    // The platform the remote-session provisioning hook seeds
    // (.claude/hooks/session-start.sh); AGP installs the compileSdk minor
    // platform itself on the first build.
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "app.snoozemo"
        // minSdk 35 (Android 15) buys requestAddTileService, POST_NOTIFICATIONS,
        // the modern Wi-Fi APIs, and the PendingIntent overload of
        // startActivityAndCollapse — the tile's whole arm path — without version
        // branches, and (raised from 34, PR #88) Modes UI, which is what makes
        // `Settings.ACTION_AUTOMATIC_ZEN_RULE_SETTINGS` resolve for the
        // Filters row (SPEC.md §11).
        minSdk = 35
        targetSdk = 36
        versionCode = if (fixedTestVersion) 1 else gitCommitCount
        versionName = if (fixedTestVersion) "test" else "$gitCommitCount+$gitShortSha"
    }

    signingConfigs {
        // CI materializes the Play upload keystore from a secret and points
        // RELEASE_KEYSTORE_FILE at it for the internal-track upload (Phase 6,
        // `docs/play-store-internal-track.md`). Play App Signing re-signs the
        // AAB with its own managed key before delivery, so this upload key
        // only authenticates to Play — losing it costs an upload-key reset,
        // never the listing. Local builds without the env var produce an
        // unsigned release build, so a fresh clone still builds cleanly with
        // no secrets (mirrors the sibling Simmo repo's release signingConfig).
        create("release") {
            // All four, or none. A partial set used to configure storeFile and
            // leave a password null, which fails deep inside apksigner with a
            // message that names neither the missing variable nor this block --
            // the shape of a mistyped secret name in CI. Fail here instead, and
            // say which ones are missing.
            if (anyReleaseKeystoreVarSet && !releaseSigningConfigured) {
                error(
                    "Partial release-keystore configuration. Set all of RELEASE_KEYSTORE_FILE, " +
                        "RELEASE_KEYSTORE_PASSWORD, RELEASE_KEY_ALIAS, RELEASE_KEY_PASSWORD — or none, " +
                        "to build unsigned. With none set, assembleRelease and bundleRelease succeed " +
                        "and emit an unsigned artifact, which Play will reject on upload.",
                )
            }

            if (releaseSigningConfigured) {
                val keystore = file(releaseKeystorePath!!)
                check(keystore.exists()) {
                    "RELEASE_KEYSTORE_FILE is set but does not exist: ${keystore.path}"
                }
                storeFile = keystore
                storePassword = releaseKeystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    // No product flavors: one build, distributed through Play (SPEC.md §3).
    // The `direct` sideload/F-Droid flavor was retired once Play approved the
    // background-location build (2026-09-12), and the `play` flavor it left
    // behind was then folded into `main` so tasks read plain `assembleRelease`.

    buildTypes {
        debug {
            // Co-installs beside a release build instead of colliding on the
            // package name.
            applicationIdSuffix = ".debug"
            // `app.snoozemo.debug` is unknown to Play — an update check would
            // always come back empty, so skip it (and the Play IPC) entirely.
            buildConfigField("boolean", "PLAY_UPDATE_CHECKS_ENABLED", "false")
            // No R8 here, deliberately. AGP disables optimization and
            // obfuscation for any debuggable build ("All code optimizations
            // and obfuscation are disabled for debuggable builds") and warns
            // when you ask anyway, so minifying this variant could only ever
            // have run the shrinker — a strict subset of what the release
            // variants already run on every pull request (the `Build release
            // APKs` step in .github/workflows/ci.yml). It bought no coverage
            // and cost a slower build, so the debug APK stays unminified and
            // fast to install. A shrunk artifact to test on a device comes
            // from `./gradlew assembleRelease`, which minifies on any machine.
        }
        release {
            // Only the Play build can be updated by Play, so only it asks.
            buildConfigField("boolean", "PLAY_UPDATE_CHECKS_ENABLED", "true")
            // Full R8 — shrinking, optimization and obfuscation — on any
            // machine, not only in CI. Play requires coverage across all three
            // from February 2027, so this is a distribution requirement rather
            // than a size choice (SPEC.md §3.7).
            //
            // Unconditional because the CI-only form meant a release APK built
            // on a developer's machine skipped R8 entirely: the one artifact
            // worth reproducing was the one nobody could reproduce, and anyone
            // testing a local release build was testing un-obfuscated code --
            // exactly where R8 bugs live. `./gradlew assembleRelease` now
            // produces the shipping configuration anywhere, which is the only
            // way to verify R8 on a handset at all.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // Only attach the signingConfig when CI (or a developer) has
            // actually populated it — an unset storeFile would fail
            // bundleRelease for anyone without the release secrets. This is the
            // same decision the guard in signingConfigs makes, read from the
            // same value rather than re-derived from one raw variable -- so the
            // two can't disagree about whether the config was populated.
            if (releaseSigningConfigured) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    buildFeatures {
        compose = true
        // Only for PLAY_UPDATE_CHECKS_ENABLED above — the release build's
        // update-check gate, mirroring the sibling Simmo repo.
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

// Roborazzi reads these as system properties, not Gradle properties, so the
// `-P` flags CI passes have to be forwarded into the test JVM. Without a flag
// the screenshot tests still run — they just render and assert without touching
// a PNG, which is what keeps `./gradlew test` from rewriting snapshots on every
// developer's machine.
tasks.withType<Test>().configureEach {
    // Robolectric 4.17's SDK 36 sandbox reads FileDescriptor internals through
    // jdk.internal.access.SharedSecrets, which java.base doesn't export; without this
    // every Robolectric test fails in setup with IllegalAccessException.
    jvmArgs("--add-exports=java.base/jdk.internal.access=ALL-UNNAMED")
    // Split Robolectric/Roborazzi classes across forks without starving the Gradle daemon's memory.
    maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceAtLeast(1)
    // Source-text tests (PlayStoreGraphicsScreenshotTest, TileTrampolineSetupTest) read every
    // non-test source set straight from the working directory: track them as task inputs so
    // the build cache reruns the tests on any edit to them. A file tree, since src/debug and
    // src/release may not exist; src/test is already an input as compiled sources and resources.
    inputs.files(fileTree("src") { exclude("test/**") })
        .withPropertyName("sourceSetFiles")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    if (project.hasProperty("roborazzi.test.record")) {
        jvmArgs("-Droborazzi.test.record=true")
        // Recording writes PNGs into src/test/snapshots/images, outside Gradle's tracked outputs
        // (after CI empties that directory), so a cached or up-to-date skip would leave it empty.
        outputs.upToDateWhen { false }
    }
    if (project.hasProperty("roborazzi.test.verify")) {
        jvmArgs("-Droborazzi.test.verify=true")
        outputs.upToDateWhen { false }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// ----------------------------------------------------------------------------
// Open-source attribution -> committed res/raw/aboutlibraries.json
// ----------------------------------------------------------------------------
// AboutLibraries' Android auto-integration needs the legacy AppExtension that
// AGP 9 removed, so the plugin can't generate res/raw for us at build time.
// Instead we commit the export as a resource and regenerate it on demand with
// `./gradlew :app:exportBundledLicenses`; CI reruns it and fails on drift. The
// Licenses page reads the committed R.raw.aboutlibraries at runtime.
//
// The committed export names exactly what the release APK bundles — Play's in-app
// update library and the Play Services stack under it. The plugin collects the
// release variant into a build-directory scratch file, and the task below writes
// the filtered resource from it.
aboutLibraries {
    collect {
        // The release variant's runtime classpath. Scoping to release
        // keeps test/debug-only artifacts (JUnit, Robolectric, Roborazzi,
        // Compose tooling) out; includePlatform = false drops BOM/platform
        // POMs that ship no runtime artifact.
        filterVariants.addAll("release")
        includePlatform = false
    }
    export {
        outputFile = layout.buildDirectory.file("aboutlibraries/all-variants.json").get().asFile
        prettyPrint = true
        // Drop the full SPDX license text: it's resolved from a network-fetched
        // SPDX list whose exact wording varies by environment, so committing it
        // would make the regenerate-and-diff CI check non-deterministic. The
        // page still shows each license's name, SPDX id, and URL.
        excludeFields.add("License.content")
    }
}

// The plugin walks the dependency *graph*, so the scratch export lists nodes
// that resolve to no bundled artifact, and the org.jetbrains.compose redirect
// modules that alias to the androidx artifacts on Android, which would render
// as duplicate rows. A Kotlin-Multiplatform library is listed once, by its root
// coordinate (androidx.compose.ui:ui for the bundled ui-android). Intersecting
// against the release runtime classpath drops the rest -- what's left is
// exactly what the APK bundles.
@Suppress("UNCHECKED_CAST")
tasks.register("exportBundledLicenses") {
    description = "Exports open-source attributions filtered to the release APK's bundled artifacts."
    group = "build"
    dependsOn("exportLibraryDefinitions")
    val scratchFile = layout.buildDirectory.file("aboutlibraries/all-variants.json")
    val runtimeClasspath = configurations.named("releaseRuntimeClasspath")
    val outputFile = file("src/main/res/raw/aboutlibraries.json")
    doLast {
        runtimeClasspath.let { classpath ->
            val bundled = classpath.get().incoming
                .artifactView { lenient(true) }.artifacts.artifacts
                .mapNotNull { it.id.componentIdentifier as? org.gradle.api.artifacts.component.ModuleComponentIdentifier }
                .map { "${it.moduleIdentifier.group}:${it.moduleIdentifier.name}" }
                // The plugin lists a Kotlin-Multiplatform library once, by its root
                // coordinate (androidx.compose.ui:ui), where the APK bundles its
                // platform artifact (ui-android).
                .flatMap { listOf(it, it.removeSuffix("-android"), it.removeSuffix("-jvm")) }
                .toSet()
            val root = groovy.json.JsonSlurper().parse(scratchFile.get().asFile) as MutableMap<String, Any?>
            val libraries = root["libraries"] as List<Map<String, Any?>>
            val ids = libraries.map { it["uniqueId"] as String }.filter { it in bundled }.toSet()
            // An org.jetbrains.compose module that redirects to its androidx namesake
            // on Android is that library under a second name, so it's left to the
            // androidx row.
            val kept = libraries.filter {
                val id = it["uniqueId"] as String
                id in bundled && !(id.startsWith("org.jetbrains.compose.") && id.replaceFirst("org.jetbrains.compose.", "androidx.compose.") in ids)
            }
            root["libraries"] = kept
            // Prune any license no longer referenced by a kept library.
            val used = kept.flatMap { (it["licenses"] as? List<String>).orEmpty() }.toSet()
            (root["licenses"] as? MutableMap<String, Any?>)?.keys?.retainAll(used)
            val out = outputFile
            out.parentFile.mkdirs()
            out.writeText(groovy.json.JsonOutput.prettyPrint(groovy.json.JsonOutput.toJson(root)) + "\n")
        }
    }
}

dependencies {
    implementation(project(":core"))
    // The shared debug log's Android half: the file sink, its crash record, and
    // the share. `:core` already brings `logging-core` through its own `api`;
    // this is the part that needs a Context. mikelward/androidlog, resolved
    // from its published Maven repository and pinned in
    // gradle/libs.versions.toml.
    implementation(libs.androidlog.logging.android)
    // The shared text size: the range, the pinch and the Compose state that
    // apply it. mikelward/androidzoom, resolved the same way; the store and the
    // Settings rows stay here, because each app keeps its settings its own way.
    implementation(libs.androidzoom.compose)
    implementation(project(":dnd"))
    implementation(project(":presence"))
    implementation(project(":tile"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    // Not used directly — pins the transitive `androidx.fragment` version the
    // `registerForActivityResult` API family needs (1.3.0+; the
    // Play Services stack alone pulls a pre-1.3 `fragment` that fails Android
    // Lint's `InvalidFragmentVersionForActivityResult` check across every
    // `registerForActivityResult` call in the app, not only the new one this
    // PR adds).
    implementation(libs.androidx.fragment)
    implementation(libs.androidx.lifecycle.runtime.compose)
    // Dispatchers.Main for the service's presence collection — stated
    // explicitly rather than leaned on transitively through Compose.
    implementation(libs.kotlinx.coroutines.android)
    // The §6.10 periodic backstop: a deferrable, batched wake per half hour
    // while armed — the cheap kind of periodic (SPEC.md §9).
    implementation(libs.androidx.work.runtime)
    // The update banner (Play's in-app update flow).
    implementation(libs.play.app.update)
    // Crash reporting (SPEC.md §12). Present in every build so the wiring
    // compiles, but inert unless the build had a google-services.json: with no
    // FirebaseApp initialized the gate reports unavailable and nothing is ever
    // collected.
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.analytics)
    implementation(libs.firebase.crashlytics)
    // Reads the committed res/raw/aboutlibraries.json for the Licenses page.
    // Only `produceLibraries` and the `Libs`/`Library` model are used -- the
    // artifact's own list UI is not.
    implementation(libs.aboutlibraries.compose.m3)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    // Debug-only, and safe only because unit tests exist for the debug build
    // type alone here — `./gradlew :app:tasks` lists `testDebugUnitTest`
    // and nothing else. This dependency is what
    // declares the activity `createAndroidComposeRule` launches, so setting
    // `testBuildType` to anything else, or turning release unit tests back on,
    // needs this moved to `testImplementation` first or the screenshot tests
    // fail on a variant that has no activity to launch.
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
