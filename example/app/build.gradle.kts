plugins {
    application
}

dependencies {
    implementation(project(":lib-core"))
    implementation(project(":lib-utils"))
}

application {
    mainClass.set("com.example.app.MainKt")
}
