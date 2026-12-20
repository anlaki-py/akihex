plugins {
    id("com.android.application")
}

val baseVersion = "0.2"

android {
    namespace = "hex.anlaki.dev"
    compileSdk = 36
    ndkVersion = "30.0.16248370"

    defaultConfig {
        applicationId = "hex.anlaki.dev"
        minSdk = 30
        targetSdk = 36
        versionCode = providers.gradleProperty("versionCode").orNull?.toInt() ?: 3
        versionName = providers.gradleProperty("versionName").getOrElse("$baseVersion.0")
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "x86_64")
            isUniversalApk = true
        }
    }

    val keystore = System.getenv("KEYSTORE_FILE")
    if (keystore != null) {
        signingConfigs.create("release") {
            storeFile = file(keystore)
            storePassword = System.getenv("KEYSTORE_PASSWORD")
            keyAlias = System.getenv("KEY_ALIAS")
            keyPassword = System.getenv("KEY_PASSWORD")
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            // JNI looks HexCore's natives up by name; nothing to gain from shrinking.
            isMinifyEnabled = false
            if (keystore != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// libhexcore.so comes from ../core through cargo-ndk. Pass -PskipCore to
// package whatever jniLibs already holds.
val buildCore by tasks.registering(Exec::class) {
    description = "Builds Hex's Rust core for both 64-bit Android ABIs"
    workingDir = rootProject.projectDir
    commandLine("bash", rootProject.file("build-core.sh").absolutePath)
    onlyIf { !project.hasProperty("skipCore") }
    // Up to date unless the core, Hex's text steps or the script changed.
    inputs.dir(rootProject.file("core/src"))
    inputs.files(rootProject.file("core/Cargo.toml"), rootProject.file("core/Cargo.lock"), rootProject.file("core/build.rs"), rootProject.file("build-core.sh"))
    outputs.dir(file("src/main/jniLibs"))
}
tasks.named("preBuild") { dependsOn(buildCore) }

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
