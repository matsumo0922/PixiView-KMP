plugins {
    id("pixiview.primitive.kmp.common")
    id("pixiview.primitive.android.library")
    id("pixiview.primitive.kmp.android")
    id("pixiview.primitive.kmp.ios")
    id("pixiview.primitive.detekt")
}

kotlin {
    android {
        namespace = "me.matsumo.fanbox.core.logs"

        withHostTest {}
    }

    sourceSets {
        commonMain.dependencies {
            implementation(project(":core:common"))
            implementation(project(":core:model"))
        }

        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }

        getByName("androidHostTest").dependencies {
            implementation(kotlin("test-junit"))
        }
    }
}

// 語彙やイベント定義だけを編集した場合も検証を再実行する。
tasks.withType<Test>().configureEach {
    inputs.file(rootProject.file("docs/analytics/logging.md"))
    inputs.dir(rootProject.file("scripts/daifuku/log_definitions"))
}
