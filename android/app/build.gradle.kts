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
        versionCode = providers.gradleProperty("quietTvMobileBuildCode")
            .map { it.toInt() }.orElse(117).get()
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
    // Remote JNI is delivered as a signed opt-in component, never packaged in the base APK.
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
// buildRemoteCore remains an explicit component build task.
val buildPackageQuery by tasks.registering(Exec::class) {
    workingDir = rootProject.projectDir.parentFile
    commandLine("python3", "scripts/build-package-query.py")
    inputs.files(rootProject.file("package-query/PackageQuery.java"), rootProject.file("../scripts/build-package-query.py"))
    outputs.file(layout.buildDirectory.file("packageQuery/assets/package-query.jar"))
}
tasks.named("preBuild").configure { dependsOn(buildPackageQuery) }
val updateTrustOverride = providers.gradleProperty("quietTvMobileUpdateTrustFile").map { file(it) }
val updateTrust = updateTrustOverride.orElse(layout.projectDirectory.file("release-config/mobile_update_trust.json").asFile)
val updateResources = layout.buildDirectory.dir("mobileUpdateTrust/res")
val generatedTrust = updateResources.map { it.file("raw/mobile_update_trust.json") }
val generateMobileUpdateTrust by tasks.registering {
    inputs.file(updateTrust)
    outputs.file(generatedTrust)
    doLast {
        val source = updateTrust.get()
        require(source.isFile && source.length() in 1L..32768L) { "手机助手发布信任配置文件缺失或大小无效" }
        source.copyTo(generatedTrust.get().asFile, overwrite = true)
    }
}
android.sourceSets.getByName("release").res.srcDir(updateResources.get().asFile)
if (updateTrustOverride.isPresent) {
    android.sourceSets.getByName("debug").res.srcDir(updateResources.get().asFile)
}
tasks.named("preBuild").configure { dependsOn(generateMobileUpdateTrust) }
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
