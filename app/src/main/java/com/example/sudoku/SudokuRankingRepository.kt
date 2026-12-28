package com.example.sudoku

import android.content.Context
import android.util.Log
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}

fun handleFirestoreError(
    exception: Throwable,
    operationType: OperationType,
    path: String?
): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val currentUser = runCatching { Firebase.auth.currentUser }.getOrNull()
    val providerInfoList = currentUser?.providerData?.map { provider ->
        JSONObject().apply {
            put("providerId", provider.providerId)
            put("email", provider.email)
        }
    } ?: emptyList()

    val authInfoJson = JSONObject().apply {
        put("userId", currentUser?.uid)
        put("email", currentUser?.email)
        put("emailVerified", currentUser?.isEmailVerified)
        put("tenantId", currentUser?.tenantId)
        put("providerInfo", JSONArray(providerInfoList))
    }

    val errorInfoJson = JSONObject().apply {
        put("error", rootError.message ?: rootError.toString())
        put("operationType", operationType.value)
        put("path", path)
        put("authInfo", authInfoJson)
    }

    val jsonString = errorInfoJson.toString()
    Log.e("FirestoreError", "Firestore Error: $jsonString")
    return jsonString
}

class SudokuRankingRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            throw IllegalStateException("Musisz zalogować się przez Google, aby korzystać z rankingu.")
        }
        return uid
    }

    private fun sanitizeDisplayName(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return "Gracz ZSME"
        return trimmed.take(40)
    }

    private fun sanitizePhotoUrl(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return null
        return trimmed.take(500)
    }

    fun observeLeaderboard(): Flow<List<SudokuRankingEntry>> = flow {
        val uid = requireUserId()
        val path = COLLECTION_PATH
        emitAll(
            db.collection(COLLECTION_PATH)
                // Strictly matches firestore.rules: allow list: if isSignedIn() && resource.data.totalScore >= 0;
                .whereGreaterThanOrEqualTo("totalScore", 0L)
                .orderBy("totalScore", Query.Direction.DESCENDING)
                .limit(100L)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        SudokuRankingEntry::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun recordGameWin(
        difficulty: SudokuDifficulty,
        elapsedSeconds: Int,
        scoreEarned: Int
    ): Result<Unit> {
        var docPath = "$COLLECTION_PATH/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val user = auth.currentUser
                ?: throw IllegalStateException("Musisz zalogować się przez Google, aby zapisać wynik.")
            val uid = user.uid
            require(uid.isNotBlank()) { "Brak identyfikatora użytkownika." }

            val safeElapsed = elapsedSeconds.coerceIn(1, 86_400).toLong()
            val safeScore = scoreEarned.coerceIn(0, 10_000).toLong()
            val defaultName = sanitizeDisplayName(user.displayName)
            val safePhoto = sanitizePhotoUrl(user.photoUrl?.toString())
            val docRef = db.collection(COLLECTION_PATH).document(uid)
            docPath = docRef.path

            db.runTransaction { tx ->
                val snapshot = tx.get(docRef)
                if (!snapshot.exists()) {
                    val easyWin = if (difficulty == SudokuDifficulty.EASY) 1L else 0L
                    val mediumWin = if (difficulty == SudokuDifficulty.MEDIUM) 1L else 0L
                    val hardWin = if (difficulty == SudokuDifficulty.HARD) 1L else 0L

                    val payload = mutableMapOf<String, Any?>(
                        "userId" to uid,
                        "displayName" to defaultName,
                        "photoUrl" to safePhoto,
                        "totalScore" to safeScore,
                        "gamesWon" to 1L,
                        "easyWins" to easyWin,
                        "mediumWins" to mediumWin,
                        "hardWins" to hardWin,
                        "bestEasySeconds" to if (difficulty == SudokuDifficulty.EASY) safeElapsed else null,
                        "bestMediumSeconds" to if (difficulty == SudokuDifficulty.MEDIUM) safeElapsed else null,
                        "bestHardSeconds" to if (difficulty == SudokuDifficulty.HARD) safeElapsed else null,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    ).filterValues { it != null }

                    tx.set(docRef, payload)
                } else {
                    val existingData = snapshot.data.orEmpty()
                    val currentTotal = (existingData["totalScore"] as? Number)?.toLong() ?: 0L
                    val currentEasy = (existingData["easyWins"] as? Number)?.toLong() ?: 0L
                    val currentMedium = (existingData["mediumWins"] as? Number)?.toLong() ?: 0L
                    val currentHard = (existingData["hardWins"] as? Number)?.toLong() ?: 0L

                    val nextEasy = currentEasy + if (difficulty == SudokuDifficulty.EASY) 1L else 0L
                    val nextMedium = currentMedium + if (difficulty == SudokuDifficulty.MEDIUM) 1L else 0L
                    val nextHard = currentHard + if (difficulty == SudokuDifficulty.HARD) 1L else 0L
                    val nextGamesWon = nextEasy + nextMedium + nextHard
                    val nextTotalScore = (currentTotal + safeScore).coerceAtMost(10_000_000L)

                    val updateMap = mutableMapOf<String, Any>(
                        "totalScore" to nextTotalScore,
                        "gamesWon" to nextGamesWon,
                        "easyWins" to nextEasy,
                        "mediumWins" to nextMedium,
                        "hardWins" to nextHard,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )

                    if (safePhoto != null && existingData["photoUrl"] == null) {
                        updateMap["photoUrl"] = safePhoto
                    }

                    when (difficulty) {
                        SudokuDifficulty.EASY -> {
                            val prevBest = (existingData["bestEasySeconds"] as? Number)?.toLong()
                            if (prevBest == null || safeElapsed < prevBest) {
                                updateMap["bestEasySeconds"] = safeElapsed
                            }
                        }
                        SudokuDifficulty.MEDIUM -> {
                            val prevBest = (existingData["bestMediumSeconds"] as? Number)?.toLong()
                            if (prevBest == null || safeElapsed < prevBest) {
                                updateMap["bestMediumSeconds"] = safeElapsed
                            }
                        }
                        SudokuDifficulty.HARD -> {
                            val prevBest = (existingData["bestHardSeconds"] as? Number)?.toLong()
                            if (prevBest == null || safeElapsed < prevBest) {
                                updateMap["bestHardSeconds"] = safeElapsed
                            }
                        }
                    }

                    tx.update(docRef, updateMap)
                }
            }.await()

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateDisplayName(newName: String): Result<Unit> {
        var docPath = "$COLLECTION_PATH/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val user = auth.currentUser
                ?: throw IllegalStateException("Musisz zalogować się przez Google, aby zmienić pseudonim.")
            val uid = user.uid
            val cleanName = newName.trim()
            require(cleanName.length in 1..40) { "Pseudonim musi mieć od 1 do 40 znaków." }

            val safePhoto = sanitizePhotoUrl(user.photoUrl?.toString())
            val docRef = db.collection(COLLECTION_PATH).document(uid)
            docPath = docRef.path

            val existing = docRef.get().await()
            if (!existing.exists()) {
                val payload = mutableMapOf<String, Any?>(
                    "userId" to uid,
                    "displayName" to cleanName,
                    "photoUrl" to safePhoto,
                    "totalScore" to 0L,
                    "gamesWon" to 0L,
                    "easyWins" to 0L,
                    "mediumWins" to 0L,
                    "hardWins" to 0L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(payload).await()
            } else {
                val updateMap = mutableMapOf<String, Any>(
                    "displayName" to cleanName,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.update(updateMap).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    companion object {
        const val COLLECTION_PATH = "sudoku_rankings"
    }
}
