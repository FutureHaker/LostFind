package com.lostfind.mobile

import android.app.Application
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.MemoryCacheSettings
import com.google.firebase.functions.FirebaseFunctions

class LostFindApp : Application() {
    override fun onCreate() {
        super.onCreate()
        if (FirebaseApp.getApps(this).isEmpty()) {
            val project = if (BuildConfig.EMULATORS) "demo-lostfind" else BuildConfig.FIREBASE_PROJECT
            FirebaseApp.initializeApp(this, FirebaseOptions.Builder()
                .setProjectId(project)
                .setApplicationId(BuildConfig.FIREBASE_APP)
                .setApiKey(BuildConfig.FIREBASE_KEY)
                .build())
        }
        val firestore = FirebaseFirestore.getInstance()
        firestore.firestoreSettings = FirebaseFirestoreSettings.Builder()
            .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build())
            .build()
        if (BuildConfig.EMULATORS) {
            val host = BuildConfig.EMULATOR_HOST
            FirebaseAuth.getInstance().useEmulator(host, 9099)
            firestore.useEmulator(host, 8080)
            FirebaseFunctions.getInstance().useEmulator(host, 5001)
        }
    }
}
