package com.example.dialinkapp.repository

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import kotlinx.coroutines.tasks.await

internal class FirestoreRepo {
    suspend fun readServerProfile(uid: String): Map<String, Any>? {
        val profile = FirebaseFirestore.getInstance()
            .collection("users").document(uid)
            .get(Source.SERVER).await()

        if (!profile.exists() || profile.metadata.isFromCache || profile.metadata.hasPendingWrites()) {
            return null
        }
        return profile.data
    }
}
