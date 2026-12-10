plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
}

val releaseVersion = providers.environmentVariable("GITHUB_REF_NAME")
  .orNull
  ?.removePrefix("v")
  ?.takeIf { Regex("^\\d+\\.\\d+(?:\\.\\d+)?$").matches(it) }
val defaultAppVersion = "1.0.6"
val appVersion = releaseVersion ?: defaultAppVersion
val semanticAppVersionCode = run {
  val parts = appVersion.split(".").map(String::toLong)
  val major = parts[0]
  val minor = parts[1]
  val patch = parts.getOrElse(2) { 0L }
  require(major <= 2_000L && minor <= 999L && patch <= 999L) {
    "App version $appVersion is outside the supported Android versionCode range."
  }
  (major * 1_000_000L + minor * 1_000L + patch).toInt()
}
val appVersionCode =
  providers.gradleProperty("appBuildCode").orNull?.let { value ->
    val buildCode =
      value.toLongOrNull()
        ?: error("Gradle property appBuildCode must be an integer.")
    require(buildCode in 1..2_100_000_000L) {
      "Android build code $buildCode is outside the supported versionCode range."
    }
    buildCode.toInt()
  } ?: semanticAppVersionCode
val githubOAuthClientId =
  providers.environmentVariable("SHELLPILOT_GITHUB_OAUTH_CLIENT_ID")
    .orElse(providers.gradleProperty("githubOAuthClientId"))
    .getOrElse("")
val escapedGitHubOAuthClientId =
  githubOAuthClientId.replace("\\", "\\\\").replace("\"", "\\\"")
val envDotFileUrlProvider =
  providers.fileContents(rootProject.layout.projectDirectory.file(".env"))
    .asText
    .map { text ->
      text.lineSequence()
        .firstOrNull { it.trimStart().startsWith("SHELLPILOT_BACKEND_URL=") }
        ?.substringAfter("SHELLPILOT_BACKEND_URL=")
        ?.trim()
        ?.removeSurrounding("\"")
        .orEmpty()
    }
    .orElse("")
val shellpilotBackendUrl =
  providers.environmentVariable("SHELLPILOT_BACKEND_URL")
    .orElse(providers.gradleProperty("shellpilotBackendUrl"))
    .orElse(envDotFileUrlProvider)
    .getOrElse("")
    .trim()
    .trimEnd('/')
val escapedShellPilotBackendUrl =
  shellpilotBackendUrl.replace("\\", "\\\\").replace("\"", "\\\"")

android {
  namespace = "com.shellpilot.app"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "com.shellpilot.app"
    minSdk = 24
    targetSdk = 36
    versionCode = appVersionCode
    versionName = appVersion

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    buildConfigField(
      "String",
      "SHELLPILOT_GITHUB_OAUTH_CLIENT_ID",
      "\"$escapedGitHubOAuthClientId\"",
    )
    buildConfigField(
      "String",
      "SHELLPILOT_BACKEND_URL",
      "\"$escapedShellPilotBackendUrl\"",
    )
  }

  signingConfigs {
    create("release") {
      storeFile =
        providers.environmentVariable("KEYSTORE_PATH").orNull?.takeIf { it.isNotBlank() }?.let(::file)
      storePassword = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD").orNull
      keyAlias = providers.environmentVariable("ANDROID_KEY_ALIAS").orNull
      keyPassword = providers.environmentVariable("ANDROID_KEY_PASSWORD").orNull
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      isCrunchPngs = false
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  packaging {
    jniLibs {
      useLegacyPackaging = true
    }
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("SHELLPILOT_BACKEND_URL")
  ignoreList.add("KV_REST_API_TOKEN")
  ignoreList.add("KV_REST_API_URL")
  ignoreList.add("VERCEL_OAUTH_CLIENT_ID")
  ignoreList.add("VERCEL_OAUTH_CLIENT_SECRET")
  ignoreList.add("VERCEL_OAUTH_SCOPES")
}

ksp {
  arg("room.incremental", "true")
  arg("room.generateKotlin", "true")
  excludedSources.from(fileTree("src/main/java/androidx/compose/material/icons"))
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
  compilerOptions {
    freeCompilerArgs.add("-Xbackend-threads=0")
  }
}

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation(platform(libs.androidx.compose.bom))
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.biometric)
  implementation(libs.androidx.browser)
  // implementation(libs.androidx.camera.camera2)
  // implementation(libs.androidx.camera.core)
  // implementation(libs.androidx.camera.lifecycle)
  // implementation(libs.androidx.camera.view)
  implementation(libs.androidx.compose.material.icons.core)
  // Replaced 85.5 MB material-icons-extended jar with the 71 used vectors under androidx/compose/material/icons/
  // implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.fragment.ktx)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  // implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.androidx.security.crypto)
  implementation(libs.coil.compose)
  implementation(libs.error.prone.annotations)
  // implementation(libs.converter.moshi)
  // implementation(libs.androidx.credentials)
  // implementation(libs.androidx.credentials.play.services)
  // implementation(libs.googleid)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  // implementation(libs.logging.interceptor)
  // implementation(libs.moshi.kotlin)
  implementation(libs.okhttp)
  // implementation(libs.play.services.location)
  // implementation(libs.retrofit)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.mockwebserver)
  testImplementation(libs.robolectric)
  testImplementation(libs.org.json)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  "ksp"(libs.androidx.room.compiler)
  // "ksp"(libs.moshi.kotlin.codegen)
}
