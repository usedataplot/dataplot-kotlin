plugins {
    id("com.android.library") version "9.5.3"
    id("com.ncorti.ktfmt.gradle") version "0.29.0"
    id("maven-publish")
    id("signing")
}

group = "io.github.usedataplot"

version = "0.1.0"

android {
    namespace = "io.github.usedataplot"
    compileSdk = 36

    defaultConfig {
        minSdk = 23
        // Apps need not compile against as new an Android as this does.
        aarMetadata { minCompileSdk = 23 }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests {
            // `android.jar` only has empty methods here.
            isReturnDefaultValues = true
            all { it.useJUnitPlatform() }
        }
    }

    lint {
        warningsAsErrors = true
        // A new release somewhere else must not break this build.
        disable += listOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
    }

    publishing {
        singleVariant("release") {
            withSourcesJar()
            withJavadocJar()
        }
    }
}

kotlin {
    explicitApi()
    compilerOptions { allWarningsAsErrors = true }
}

ktfmt { kotlinLangStyle() }

dependencies {
    testImplementation("org.junit.jupiter:junit-jupiter:6.1.3")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:6.1.3")
    // On a phone this is part of Android.
    testImplementation("org.json:json:20261213")
}

publishing {
    publications {
        register<MavenPublication>("release") {
            artifactId = "dataplot-android"
            afterEvaluate { from(components["release"]) }
            pom {
                name = "DataPlot for Android"
                description = "Product analytics for Android apps, with privacy rules built in"
                url = "https://github.com/usedataplot/dataplot-kotlin"
                licenses {
                    license {
                        name = "MIT"
                        url = "https://opensource.org/license/mit"
                    }
                }
                developers { developer { name = "DataPlot" } }
                scm {
                    url = "https://github.com/usedataplot/dataplot-kotlin"
                    connection = "scm:git:https://github.com/usedataplot/dataplot-kotlin.git"
                }
            }
        }
    }
    // What is uploaded to Maven Central.
    repositories {
        maven {
            name = "bundle"
            url = uri(layout.buildDirectory.dir("bundle"))
        }
    }
}

// Only for a release, so nobody else needs a key.
if (providers.gradleProperty("signing.gnupg.keyName").isPresent) {
    signing {
        useGpgCmd()
        sign(publishing.publications["release"])
    }
}
