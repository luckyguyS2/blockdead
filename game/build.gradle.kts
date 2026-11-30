dependencies {
    compileOnly(project(":api"))
}

tasks.processResources {
    val props = mapOf("version" to project.version.toString())
    inputs.properties(props)
    filesMatching("blockdead-version.txt") { expand(props) }
}

tasks.jar {
    archiveFileName.set("blockdead-game.jar")
}
