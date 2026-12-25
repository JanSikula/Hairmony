import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Čistá logika bez Androidu: ceník, výpočet ceny, hledání termínů, pravidla SMS.
// Testy běží rychle na počítači i v GitHub Actions: ./gradlew :core:test
plugins {
    id("org.jetbrains.kotlin.jvm")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    // Jen kreslení QR kódu (v testech i čtení zpátky).
    implementation("com.google.zxing:core:3.5.3")
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
    systemProperty("sluzby", rootProject.file("app/src/main/assets/sluzby.json").absolutePath)
    // Změna ceníku musí testy spustit znovu.
    inputs.file(rootProject.file("app/src/main/assets/sluzby.json"))
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
