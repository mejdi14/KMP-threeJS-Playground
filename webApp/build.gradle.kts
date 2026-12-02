plugins {
    alias(libs.plugins.kotlinMultiplatform)
}

// The home screen is the island diorama: ship its exported data next to the app's own resources.
val syncIslandResources = tasks.register<Sync>("syncIslandResources") {
    from(project(":islandDiorama").layout.projectDirectory.dir("src/jsMain/resources/data")) {
        into("island-data")
    }
    into(layout.buildDirectory.dir("generated/islandResources"))
}

kotlin {
    js {
        browser {
            commonWebpackConfig {
                outputFileName = "film.js"
            }
        }
        binaries.executable()
    }

    sourceSets {
        jsMain {
            resources.srcDir(syncIslandResources)
            dependencies {
                implementation(project(":islandDiorama"))
                implementation(npm("three", "0.183.2"))
            }
        }
    }
}
