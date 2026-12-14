plugins {
    alias(libs.plugins.android.application) apply false
    // AGP 9 har inbyggt Kotlin. Raden låser bara vilken Kotlin-version som används.
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.room) apply false
}
