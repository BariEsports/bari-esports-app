import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Phone number is supplied at build time only — NEVER committed to git.
// Pass via -PREG_PHONE=91XXXXXXXXXX or env var REG_PHONE=91XXXXXXXXXX.
val rawRegPhone: String = (project.findProperty("REG_PHONE") as String?)
    ?: System.getenv("REG_PHONE")
    ?: ""
val regPhoneDigits: String = rawRegPhone.replace(Regex("[^0-9]"), "")

// Optional release signing config from environment variables or untracked key.properties.
val keyPropsFile = rootProject.file("key.properties")
val keyProps = Properties().apply {
    if (keyPropsFile.exists()) {
        keyPropsFile.inputStream().use { load(it) }
    }
}
val keystorePath: String? = System.getenv("KEYSTORE_FILE") ?: keyProps.getProperty("storeFile")
val keystorePassword: String? = System.getenv("KEYSTORE_PASSWORD") ?: keyProps.getProperty("storePassword")
val keyAliasValue: String? = System.getenv("KEY_ALIAS") ?: keyProps.getProperty("keyAlias")
val keyPasswordValue: String? = System.getenv("KEY_PASSWORD") ?: keyProps.getProperty("keyPassword")
val hasReleaseSigning = !keystorePath.isNullOrBlank() &&
    file(keystorePath).exists() &&
    !keystorePassword.isNullOrBlank() &&
    !keyAliasValue.isNullOrBlank() &&
    !keyPasswordValue.isNullOrBlank()

android {
    namespace = "com.bariesports.register"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.bariesports.register"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"

        buildConfigField("String", "REG_PHONE", "\"$regPhoneDigits\"")
    }

    buildFeatures {
        buildConfig = true
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(keystorePath!!)
                storePassword = keystorePassword
                keyAlias = keyAliasValue
                keyPassword = keyPasswordValue
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")

    testImplementation("junit:junit:4.13.2")
}
