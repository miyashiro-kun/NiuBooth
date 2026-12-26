import java.net.URL
plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "id.photobooth"
    compileSdk = 34
    defaultConfig { applicationId = "id.photobooth"; minSdk = 26; targetSdk = 34
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt(); versionName = "1.0.$versionCode" }
    val ks = System.getenv("KEYSTORE_FILE")
    if (ks != null) signingConfigs.create("rilis") {
        storeFile = file(ks); storePassword = System.getenv("KEYSTORE_PASSWORD")
        keyAlias = System.getenv("KEY_ALIAS"); keyPassword = System.getenv("KEY_PASSWORD")
        enableV1Signing = true; enableV2Signing = true; enableV3Signing = true }
    buildTypes { release { signingConfig = signingConfigs.getByName(if (ks != null) "rilis" else "debug") } }
    androidResources { noCompress += listOf("task", "tflite") }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.activity:activity-ktx:1.9.1")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.print:print:1.0.0")
    for (m in listOf("camera2", "lifecycle", "view")) implementation("androidx.camera:camera-$m:1.3.4")
    implementation("com.google.mediapipe:tasks-vision:0.10.14")
}
tasks.register("downloadGestureModel") { doLast {
    val face = file("src/main/assets/face_landmarker.task")
    if (!face.exists()) { face.parentFile.mkdirs()
        URL("https://storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/1/face_landmarker.task")
            .openStream().use { i -> face.outputStream().use { i.copyTo(it) } } }
    val f = file("src/main/assets/gesture_recognizer.task")
    if (!f.exists()) { f.parentFile.mkdirs()
        URL("https://storage.googleapis.com/mediapipe-models/gesture_recognizer/gesture_recognizer/float16/1/gesture_recognizer.task")
            .openStream().use { i -> f.outputStream().use { i.copyTo(it) } } }
    val seg = file("src/main/assets/selfie_segmenter.tflite")
    if (!seg.exists()) { seg.parentFile.mkdirs()
        URL("https://huggingface.co/litert-community/MediaPipe-ImageSegmenter-Selfie-Square/resolve/main/selfie_segmenter.tflite")
            .openStream().use { i -> seg.outputStream().use { i.copyTo(it) } } }
} }
tasks.named("preBuild") { dependsOn("downloadGestureModel") }
