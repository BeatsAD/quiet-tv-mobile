import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}
android {
    namespace = "home.quiet.mobile"
    compileSdk = 37
    defaultConfig {
        applicationId = "home.quiet.mobile"
        minSdk = 26
        targetSdk = 37
        versionCode = 73
        versionName = "0.1.0"
        ndk { abiFilters += "arm64-v8a" }
        resValue("string", "app_name", "QuietTV 助手")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        javaCompileOptions.annotationProcessorOptions.arguments["room.schemaLocation"] = "$projectDir/schemas"
    }
    signingConfigs {
        create("mobileDebug") {
            val local = Properties()
            val config = rootProject.file("../private/android-debug-signing.properties")
            if (config.exists()) {
                config.inputStream().use(local::load)
                storeFile = rootProject.file("../private/mobile-debug.p12")
                storePassword = local.getProperty("storePassword")
                keyAlias = local.getProperty("keyAlias")
                keyPassword = storePassword
            }
        }
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            resValue("string", "app_name", "QuietTV 助手开发版")
            signingConfig = signingConfigs.getByName("mobileDebug")
        }
        release { isMinifyEnabled = false }
    }
    buildFeatures { compose = true; buildConfig = true; resValues = true }
    sourceSets.getByName("main").assets.srcDir("../licenses")
    sourceSets.getByName("main").assets.srcDir(layout.buildDirectory.dir("packageQuery/assets").get().asFile)
    sourceSets.getByName("main").jniLibs.srcDir(layout.buildDirectory.dir("remoteJni").get().asFile)
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
val buildRemoteCore by tasks.registering(Exec::class) {
    workingDir = rootProject.projectDir.parentFile
    commandLine("sh", "scripts/build-remote-core.sh")
    inputs.files(rootProject.fileTree("remote-core") { exclude("**/build/**") }, rootProject.file("../scripts/build-remote-core.sh"))
    outputs.dir(layout.buildDirectory.dir("remoteJni/arm64-v8a"))
}
tasks.named("preBuild").configure { dependsOn(buildRemoteCore) }
val buildPackageQuery by tasks.registering(Exec::class) {
    workingDir = rootProject.projectDir.parentFile
    commandLine("python3", "scripts/build-package-query.py")
    inputs.files(rootProject.file("package-query/PackageQuery.java"), rootProject.file("../scripts/build-package-query.py"))
    outputs.file(layout.buildDirectory.file("packageQuery/assets/package-query.jar"))
}
tasks.named("preBuild").configure { dependsOn(buildPackageQuery) }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.lifecycle.compose)
    implementation(libs.room.runtime)
    annotationProcessor(libs.room.compiler)
    implementation(libs.datastore.preferences)
    implementation(libs.coroutines.android)
    implementation(libs.adb.pairing)
    implementation(libs.conscrypt)
    implementation(libs.bcpkix)
    implementation(libs.apksig)
    implementation(libs.zxing)
    testImplementation(libs.junit)
    testImplementation("org.json:json:20240303")
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
    debugImplementation(libs.compose.ui.manifest)
}
