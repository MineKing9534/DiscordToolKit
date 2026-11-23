plugins {
    alias(libs.plugins.kotlin.serialization)
    id("publish")
}

dependencies {
    compileOnly(libs.jda)

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.cbor)
    implementation(libs.kotlin.logging)

    testImplementation(libs.kotlin.test.junit5)
    testRuntimeOnly(libs.junit.jupiter.engine)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
}
