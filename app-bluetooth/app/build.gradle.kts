plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Datos privados (claves, MAC e identificador del móvil): solo en el .env de la raíz, que no se sube a git.
val env = rootDir.parentFile.resolve(".env").takeIf { it.isFile }?.readLines().orEmpty()
    .filter { "=" in it && !it.trimStart().startsWith("#") }
    .associate { it.substringBefore("=").trim() to it.substringAfter("=").trim() }

fun privado(nombre: String, formato: String) = env[nombre].orEmpty().also {
    require(Regex(formato).matches(it)) { "Falta $nombre en el archivo .env, o no tiene el formato correcto" }
}

android {
    namespace = "com.casa.luces"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.casa.luces"
        minSdk = 26
        targetSdk = 35
        versionCode = 3
        versionName = "1.0.1"
        buildConfigField("String", "LAMPARA_MAC", "\"${privado("LAMPARA_MAC", "([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}")}\"")
        buildConfigField("String", "LAMPARA_KEY", "\"${privado("LAMPARA_KEY", "[!-~&&[^\\\\\"$]]{16}")}\"")
        buildConfigField("int", "LAMPARA_NODO", privado("LAMPARA_NODO", "[0-9]{0,5}").ifEmpty { "0" })
        buildConfigField("String", "TECHO_MAC", "\"${privado("TECHO_MAC", "([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}")}\"")
        buildConfigField("String", "TECHO_KEY", "\"${privado("TECHO_KEY", "[!-~&&[^\\\\\"$]]{16}")}\"")
        buildConfigField("int", "TECHO_NODO", privado("TECHO_NODO", "[0-9]{0,5}").ifEmpty { "0" })
        buildConfigField("String", "CASA_KEY", "\"${privado("CASA_KEY", "[0-9A-Fa-f]{32}")}\"")
        buildConfigField("int", "MOVIL_ID", "0x" + privado("MOVIL_ID", "[0-9A-Fa-f]{4}"))
    }
    buildFeatures { buildConfig = true; compose = true }
    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName("debug") // app personal, instalada a mano
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.9.3")
    testImplementation("junit:junit:4.13.2")
}
