// GitHub Actions 가 BD_VERSION 을 넣어 준다. 직접 빌드하면 dev 버전이 된다.
val bdVersion = System.getenv("BD_VERSION") ?: "0.1.0-dev"

subprojects {
    apply(plugin = "java-library")

    version = bdVersion

    repositories {
        mavenCentral()
        maven("https://repo.papermc.io/repository/maven-public/")
    }

    extensions.configure<JavaPluginExtension> {
        toolchain.languageVersion.set(JavaLanguageVersion.of(25))
    }

    tasks.withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
    }

    dependencies {
        "compileOnly"("io.papermc.paper:paper-api:26.3.build.263-stable")
    }
}
