plugins {
    id("com.android.application")
    kotlin("android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}
val sideBySidePreview = providers.gradleProperty("sideBySidePreview").orNull == "true"
val pilotPreview = providers.gradleProperty("pilotPreview").orNull == "true"
val pilotEndpoint = providers.gradleProperty("pilotEndpoint").orNull.orEmpty()
require(!pilotPreview || pilotEndpoint.matches(Regex("https://[a-z0-9.-]+\\.workers\\.dev"))) {
    "Pilot builds require a dedicated HTTPS workers.dev endpoint"
}

android {
    namespace = "com.example.sharedshopping"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.example.sharedshopping"
        minSdk = 26
        targetSdk = 36
        versionCode = 4
        versionName = "0.1.3"
        buildConfigField("boolean", "PILOT_MODE", "false")
        buildConfigField("String", "PILOT_ENDPOINT", "\"\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        testInstrumentationRunnerArguments["localSync"] =
            providers.gradleProperty("localSyncTest").orElse("false").get()
        manifestPlaceholders["launcherLabel"] = "@string/app_name"
    }
    testOptions {
        managedDevices {
            localDevices {
                create("pixel2api34") {
                    device = "Pixel 2"
                    apiLevel = 34
                    systemImageSource = "aosp"
                }
            }
        }
    }
    buildTypes {
        debug {
            applicationIdSuffix = when {
                pilotPreview -> ".pilot"
                sideBySidePreview -> ".preview"
                else -> ".dev"
            }
            if (pilotPreview) {
                manifestPlaceholders["launcherLabel"] = "@string/app_name_pilot"
                buildConfigField("boolean", "PILOT_MODE", "true")
                buildConfigField("String", "PILOT_ENDPOINT", "\"$pilotEndpoint\"")
            } else if (sideBySidePreview) {
                manifestPlaceholders["launcherLabel"] = "@string/app_name_preview"
            }
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.room:room-runtime:2.8.3")
    implementation("androidx.room:room-ktx:2.8.3")
    ksp("androidx.room:room-compiler:2.8.3")
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.10.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4-accessibility")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
ksp { arg("room.schemaLocation", "$projectDir/schemas") }
