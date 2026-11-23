plugins {
    id("publish")
}

dependencies {
    implementation(project(":localization"))

    implementation(libs.jda)
    implementation(libs.kotlinpoet)
    implementation(libs.kotlinpoet.ksp)
    compileOnly(libs.ksp.api)
}
