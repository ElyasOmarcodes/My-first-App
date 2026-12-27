plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.android)
}

android {
  namespace = "com.elyas.multiling"
  compileSdk = 36

  defaultConfig {
    // The app's permanent identity on Google Play. Never change it after the
    // first upload: Play treats a different id as a different app.
    applicationId = "com.elyasomar.keyflux"
    minSdk = 24
    targetSdk = 36
    versionCode = 69
    versionName = "1.6.0"
    // the app ships Pashto (default), Farsi and English; keep exactly those
    // locales so androidx's other translations are trimmed from the APK.
    // NOTE: every locale we ship MUST be listed here or its values-* folder
    // is stripped at build time.
    resourceConfigurations += setOf("en", "fa", "ps")
  }

  signingConfigs {
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
    create("releaseConfig") {
      // proper release key (JKS in the repo) — required by Play Store,
      // which rejects debug/test-signed uploads
      storeFile = file("${rootDir}/keystore/hindukush-release.jks")
      storePassword = "hindukush2026"
      keyAlias = "hindukush"
      keyPassword = "hindukush2026"
    }
  }

  buildTypes {
    release {
      // shrink hard: R8 + resource shrinking keep the APK small
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfig = signingConfigs.getByName("releaseConfig")
    }
    debug {
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }

  // notes from the libraries' builds, of no use on a phone
  packaging { resources { excludes += setOf("kotlin/**", "**/*.kotlin_builtins", "kotlin-tooling-metadata.json",
    "DebugProbesKt.bin", "META-INF/*.version", "META-INF/com/**", "/*.properties") } }
  // the dictionaries are packed already
  androidResources { noCompress += "kfp" }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }

  kotlinOptions {
    jvmTarget = "17"
  }

  testOptions {
    unitTests {
      isIncludeAndroidResources = true
      all {
        it.maxHeapSize = "3g"
        it.systemProperty("robolectric.graphicsMode", "NATIVE")
        // -Pshots=<dir> writes the pictures; without it the tests only check
        // that every screen draws
        it.systemProperty("shots", (project.findProperty("shots") ?: "").toString())
        it.systemProperty("shotNames", (project.findProperty("shotNames") ?: "").toString())
        // -Pbench=<dir> measures the dictionary engine on the texts there
        it.systemProperty("bench", (project.findProperty("bench") ?: "").toString())
        it.systemProperty("benchLang", (project.findProperty("benchLang") ?: "").toString())
        (project.findProperty("robolectricRepo") as String?)?.let { r ->
          it.systemProperty("robolectric.dependency.repo.url", r)
        }
      }
    }
  }
}

dependencies {
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.appcompat)
  implementation(libs.androidx.preference)
  // names the keys for screen readers
  implementation(libs.androidx.customview)
  // how password-manager chips in the suggestion strip should look
  implementation(libs.androidx.autofill)
  // Material 3 components: the native switches, sliders, segmented buttons,
  // bottom navigation and app bars that make the app feel like an app
  implementation(libs.material)
  // Google Play in-app updates: a newer version on Play blocks the app until
  // it is installed (works through the Play Store app; no INTERNET needed)
  implementation(libs.play.app.update)
  // the colour wheel and brightness slider behind every "pick a colour"
  implementation(libs.color.picker)

  // renders the keyboard and the screens to PNG on the JVM (see ScreensTest)
  testImplementation(libs.junit)
  testImplementation(libs.robolectric)
}
