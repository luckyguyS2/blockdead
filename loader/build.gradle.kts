dependencies {
    implementation(project(":api"))
}

tasks.processResources {
    val props = mapOf("version" to project.version.toString())
    inputs.properties(props)
    filesMatching("plugin.yml") { expand(props) }
}

tasks.jar {
    archiveFileName.set("blockdead-loader.jar")
    dependsOn(configurations.runtimeClasspath)
    // api 모듈의 클래스를 로더 jar 에 포함한다.
    from({ configurations.runtimeClasspath.get().map { zipTree(it) } }) {
        exclude("META-INF/MANIFEST.MF")
    }
}
