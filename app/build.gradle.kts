import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

android {
    namespace = "com.hayesbh.averyscoloringbook"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.hayesbh.averyscoloringbook"
        minSdk = 30
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        animationsDisabled = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)

    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.gson)
    ksp(libs.androidx.room.compiler)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)

    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.espresso.core)
}

room {
    schemaDirectory("$projectDir/schemas")
}

val validateCatalog by tasks.registering(Exec::class) {
    group = "verification"
    description = "Validates the packaged drawing catalog and path metadata."
    commandLine(
        "python3",
        rootProject.file("tools/content-validator/validate_catalog.py").absolutePath,
        project.file("src/main/assets/catalog/catalog.json").absolutePath,
    )
}

val testCatalogValidator by tasks.registering(Exec::class) {
    group = "verification"
    description = "Exercises catalog validation with 250 synthetic drawings."
    environment("PYTHONDONTWRITEBYTECODE", "1")
    commandLine(
        "python3",
        rootProject.file(
            "tools/content-validator/test_validate_catalog.py",
        ).absolutePath,
    )
}

tasks.named("preBuild").configure {
    dependsOn(validateCatalog)
}

tasks.named("check").configure {
    dependsOn(testCatalogValidator)
}
