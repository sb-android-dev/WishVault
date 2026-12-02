import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinJvm)
}

// Consumed as "com.sbdev.project.wishvault:product-parsing" (substituted by includeBuild).
group = "com.sbdev.project.wishvault"
version = "1.0"

// Java 17 bytecode: the app targets 17 and the backend runs on 21. No toolchain, so whatever JDK
// runs the including build compiles this one too (no extra JDK download in CI or Docker).
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    api(libs.jsoup)
    api(libs.kotlinx.serialization.json)
    // jsoup marks nullability with JSpecify but doesn't ship it; the compiler needs it to read the types.
    compileOnly(libs.jspecify)

    testImplementation(libs.junit)
}
