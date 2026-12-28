import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  alias(libs.plugins.kotlinMultiplatform)
  alias(libs.plugins.composeMultiplatform)
  alias(libs.plugins.kotlinCompose)
}

kotlin {
  jvm("desktop") {
    compilerOptions {
      jvmTarget.set(JvmTarget.JVM_21)
    }
  }

  sourceSets {
    val desktopMain = getByName("desktopMain")
    desktopMain.dependencies {
      implementation(project(":shared"))
      implementation(compose.desktop.currentOs)
    }
  }
}

compose.desktop {
  application {
    mainClass = "alphainterplanetary.thinker.MainKt"
    if (System.getProperty("os.name").contains("Mac")) {
      jvmArgs += listOf("-Xdock:name=Alpha Thinker")
    }

    nativeDistributions {
      packageName = "Alpha Thinker"
    }
  }
}