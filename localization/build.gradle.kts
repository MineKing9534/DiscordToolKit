plugins {
    id("publish")
}

dependencies {
    implementation(project(":core"))

    compileOnly(libs.jda)
    implementation(libs.snakeyaml.engine)
    implementation(libs.icu4j)
}
