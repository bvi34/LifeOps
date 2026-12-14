plugins {
    // Prep — the suite's morning check: what each person in the household should wear today. Like
    // the others it is a *library* module consumed by the Operations Sandbox container app (:app);
    // it owns no launcher or Application of its own.
    //
    // Prep owns almost nothing, on purpose. *Who* is in the household and how old they are belongs
    // to People; *what the weather will do* belongs to LifeOps' weather stack (NWS client, offline
    // cache, background refresh). Prep reads both live, in-process, and adds the one thing neither
    // has: the rule that turns "feels like 31° at 7 AM" and "20 months old" into "winter coat, hat
    // and gloves, no puffy coat in the car seat". The arrows point out of it and never in.
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.prep.app"
    compileSdk = 36

    defaultConfig {
        minSdk = 34
        // Code shrinking is the consuming app's (:app) responsibility.
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    kotlinOptions {
        jvmTarget = "11"
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    // The suite's shared appearance — one theme, one store, this app's colour identity in it.
    implementation(project(":suiteui"))
    // AppId, and the backup contract this app's very small slice implements.
    implementation(project(":backupkit"))
    // The household: who is in it (the "household member" tick) and their birth dates.
    implementation(project(":people"))
    // The weather: the cached NWS forecast and WeatherMath's feels-like. Read, never written —
    // Prep asks for a refresh when the reading has aged out, exactly as the home tile does.
    implementation(project(":lifeops"))
    // Health: an open illness, medicines with set times, allergies and asthma — what changes what
    // somebody carries. Read, never written.
    implementation(project(":health"))
    // Logistics: the pantry (what is on the shelf, what is in the freezer) and the grocery list
    // the week's missing ingredients go onto. Meals themselves are LifeOps' menu rows.
    implementation(project(":logistics"))
    // The pollen key: a device-bound working copy (:securestore) mirrored into the vault (:vaultkit),
    // Finance's bargain for its bank tokens.
    implementation(project(":vaultkit"))
    implementation(project(":securestore"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.kotlinx.coroutines.android)
    // The evening and morning notifications.
    implementation(libs.androidx.work.runtime.ktx)
    // Parsing Google's pollen response and the checklist file; pure JVM, already in the catalogue.
    implementation(libs.gson)
    debugImplementation(libs.androidx.ui.tooling)

    // The clothing rules are the whole of this app's judgement, and none of them touch Android:
    // see logic/. They are tested on the JVM.
    testImplementation("junit:junit:4.13.2")
    testImplementation(libs.gson)
}
