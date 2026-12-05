plugins {
    alias(libs.plugins.kotlin.serialization)
    id("publish")
    id("toolkit-test")
    `java-test-fixtures`
}

dependencies {
    compileOnly(libs.jda)

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.cbor)
    implementation(libs.kotlin.logging)

    testFixturesApi(libs.jda)
    testFixturesApi(libs.kotlin.compiler.embeddable)
    testFixturesImplementation(libs.trove4j)
}
