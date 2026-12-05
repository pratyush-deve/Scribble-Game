package com.pratyush.scribble.core.network.repository

import android.util.Log
import com.google.firebase.database.ChildEventListener
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.MutableData
import com.google.firebase.database.ServerValue
import com.google.firebase.database.Transaction
import com.google.firebase.database.ValueEventListener
import com.pratyush.scribble.core.common.result.AppResult
import com.pratyush.scribble.core.model.ChatMessage
import com.pratyush.scribble.core.model.ChatMessageType
import com.pratyush.scribble.core.model.DefaultWordBankDataSource
import com.pratyush.scribble.core.model.DrawingReaction
import com.pratyush.scribble.core.model.DrawingStroke
import com.pratyush.scribble.core.model.DrawerSecretState
import com.pratyush.scribble.core.model.GamePhase
import com.pratyush.scribble.core.model.GameScoringEngine
import com.pratyush.scribble.core.model.GameStateSnapshot
import com.pratyush.scribble.core.model.GuessResult
import com.pratyush.scribble.core.model.MaskedWord
import com.pratyush.scribble.core.model.Player
import com.pratyush.scribble.core.model.WordBankDataSource
import com.pratyush.scribble.core.model.WordChoice
import com.pratyush.scribble.core.model.WordDifficulty
import com.pratyush.scribble.core.network.model.FirebaseChatMessageDto
import com.pratyush.scribble.core.network.model.FirebaseDrawerSecretDto
import com.pratyush.scribble.core.network.model.FirebaseGameStateDto
import com.pratyush.scribble.core.network.model.FirebaseStrokeDto
import com.pratyush.scribble.core.network.model.FirebaseWordChoiceDto
import com.google.firebase.functions.FirebaseFunctions
import com.pratyush.scribble.core.model.ReplayVotingState
import com.pratyush.scribble.core.network.model.FirebaseReplayVotingDto
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

class FirebaseGameRepository(
    private val database: FirebaseDatabase = FirebaseDatabase.getInstance(),
    private val wordBankDataSource: WordBankDataSource = DefaultWordBankDataSource(),
    private val functions: FirebaseFunctions = FirebaseFunctions.getInstance("us-central1")
) : GameRepository {

    private val roomsRef: DatabaseReference = database.getReference("rooms")
    private val secretsRef: DatabaseReference = database.getReference("gameSecrets")
    private val roomTimersRef: DatabaseReference = database.getReference("roomTimers")
    private val usedWordIdsByRoom = java.util.concurrent.ConcurrentHashMap<String, MutableSet<String>>()

    companion object {
        private const val TAG = "FirebaseGameRepository"
        const val SELECTION_WINDOW_MS = 10_000L
    }

    override fun observeGameState(roomId: String): Flow<GameStateSnapshot?> = callbackFlow {
        val ref = roomsRef.child(roomId).child("gameState")
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (!snapshot.exists()) {
                    trySend(null)
                    return
                }
                try {
                    val dto = snapshot.getValue(FirebaseGameStateDto::class.java)
                    if (dto != null) {
                        val phase = runCatching { GamePhase.valueOf(dto.phase) }.getOrDefault(GamePhase.SELECTING_WORD)
                        trySend(
                            GameStateSnapshot(
                                phase = phase,
                                round = dto.round,
                                totalRounds = dto.totalRounds,
                                turnNumber = dto.turnNumber,
                                turnId = dto.turnId,
                                drawerId = dto.drawerId,
                                turnDeadline = dto.turnDeadline,
                                maskedWord = dto.maskedWord,
                                wordLength = dto.wordLength,
                                wordHash = dto.wordHash,
                                revealedWord = dto.revealedWord,
                                correctGuessers = dto.correctGuessers,
                                turnOrder = dto.turnOrder,
                                clearSeq = dto.clearSeq,
                                scores = dto.scores
                            )
                        )
                    } else {
                        trySend(null)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error parsing gameState snapshot", e)
                }
            }

            override fun onCancelled(error: DatabaseError) {
                close(error.toException())
            }
        }
        ref.addValueEventListener(listener)
        awaitClose { ref.removeEventListener(listener) }
    }

    override fun observeDrawingStrokes(roomId: String, turnId: String): Flow<List<DrawingStroke>> = callbackFlow {
        if (turnId.isBlank()) {
            trySend(emptyList())
            awaitClose { }
            return@callbackFlow
        }
        val strokesRef = roomsRef.child(roomId).child("drawing").child(turnId).child("strokes")
        val strokesById = LinkedHashMap<String, FirebaseStrokeDto>()

        fun emitSortedStrokes() {
            val list = strokesById.values
                .sortedBy { it.seq }
                .map { it.toDrawingStroke() }
            trySend(list)
        }

        val listener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                val key = snapshot.key ?: return
                val dto = snapshot.getValue(FirebaseStrokeDto::class.java) ?: return
                if (dto.deleted) {
                    strokesById.remove(key)
                } else {
                    strokesById[key] = dto
                }
                emitSortedStrokes()
            }

            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {
                val key = snapshot.key ?: return
                val dto = snapshot.getValue(FirebaseStrokeDto::class.java) ?: return
                if (dto.deleted) {
                    strokesById.remove(key)
                } else {
                    strokesById[key] = dto
                }
                emitSortedStrokes()
            }

            override fun onChildRemoved(snapshot: DataSnapshot) {
                val key = snapshot.key ?: return
                if (strokesById.remove(key) != null) {
                    emitSortedStrokes()
                }
            }

            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) = Unit

            override fun onCancelled(error: DatabaseError) {
                close(error.toException())
            }
        }
        strokesRef.addChildEventListener(listener)
        awaitClose { strokesRef.removeEventListener(listener) }
    }

    override fun observeChatMessages(roomId: String): Flow<List<ChatMessage>> = callbackFlow {
        val chatRef = roomsRef.child(roomId).child("chat")
        val messagesById = LinkedHashMap<String, ChatMessage>()

        fun parseMessage(snapshot: DataSnapshot): ChatMessage? {
            val dto = snapshot.getValue(FirebaseChatMessageDto::class.java) ?: return null
            val type = runCatching { ChatMessageType.valueOf(dto.type) }.getOrDefault(ChatMessageType.CHAT)
            return ChatMessage(
                id = dto.id.ifEmpty { snapshot.key.orEmpty() },
                senderId = dto.senderId,
                senderName = dto.senderName,
                text = dto.text,
                timestamp = dto.timestamp,
                type = type
            )
        }

        fun emitSortedMessages() {
            trySend(messagesById.values.sortedBy { it.timestamp })
        }

        val listener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                val key = snapshot.key ?: return
                val msg = parseMessage(snapshot) ?: return
                messagesById[key] = msg
                emitSortedMessages()
            }

            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {
                val key = snapshot.key ?: return
                val msg = parseMessage(snapshot) ?: return
                messagesById[key] = msg
                emitSortedMessages()
            }

            override fun onChildRemoved(snapshot: DataSnapshot) {
                val key = snapshot.key ?: return
                if (messagesById.remove(key) != null) {
                    emitSortedMessages()
                }
            }

            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) = Unit

            override fun onCancelled(error: DatabaseError) {
                close(error.toException())
            }
        }
        chatRef.addChildEventListener(listener)
        awaitClose { chatRef.removeEventListener(listener) }
    }

    override fun observeDrawerSecret(roomId: String, playerId: String): Flow<DrawerSecretState?> = callbackFlow {
        val secretRef = secretsRef.child(roomId).child(playerId)
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (!snapshot.exists()) {
                    trySend(null)
                    return
                }
                try {
                    val dto = snapshot.getValue(FirebaseDrawerSecretDto::class.java)
                    if (dto != null) {
                        val choices = dto.wordChoices.map {
                            val diff = runCatching { WordDifficulty.valueOf(it.difficulty) }.getOrDefault(WordDifficulty.MEDIUM)
                            WordChoice(it.id, it.word, diff)
                        }
                        trySend(
                            DrawerSecretState(
                                turnId = dto.turnId,
                                drawerId = dto.drawerId,
                                selectedWord = dto.selectedWord,
                                wordChoices = choices
                            )
                        )
                    } else {
                        trySend(null)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error parsing secret snapshot", e)
                }
            }

            override fun onCancelled(error: DatabaseError) {
                close(error.toException())
            }
        }
        secretRef.addValueEventListener(listener)
        awaitClose { secretRef.removeEventListener(listener) }
    }

    override fun observeReactions(roomId: String, turnId: String): Flow<Map<String, DrawingReaction>> = callbackFlow {
        if (turnId.isBlank()) {
            trySend(emptyMap())
            awaitClose { }
            return@callbackFlow
        }
        val reactionsRef = roomsRef.child(roomId).child("reactions").child(turnId)
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val map = mutableMapOf<String, DrawingReaction>()
                for (child in snapshot.children) {
                    val key = child.key ?: continue
                    val str = child.getValue(String::class.java) ?: continue
                    val reaction = runCatching { DrawingReaction.valueOf(str) }.getOrNull()
                    if (reaction != null) {
                        map[key] = reaction
                    }
                }
                trySend(map)
            }

            override fun onCancelled(error: DatabaseError) {
                close(error.toException())
            }
        }
        reactionsRef.addValueEventListener(listener)
        awaitClose { reactionsRef.removeEventListener(listener) }
    }

    override suspend fun submitReaction(
        roomId: String,
        turnId: String,
        playerId: String,
        reaction: DrawingReaction
    ): AppResult<Unit> = suspendCancellableCoroutine { cont ->
        if (turnId.isBlank() || playerId.isBlank()) {
            cont.resume(AppResult.Error("Invalid turnId or playerId"))
            return@suspendCancellableCoroutine
        }
        val ref = roomsRef.child(roomId).child("reactions").child(turnId).child(playerId)
        ref.setValue(reaction.name) { error, _ ->
            if (error != null) {
                cont.resume(AppResult.Error(error.message))
            } else {
                cont.resume(AppResult.Success(Unit))
            }
        }
    }

    override suspend fun sendStroke(
        roomId: String,
        turnId: String,
        stroke: DrawingStroke,
        seq: Long
    ): AppResult<Unit> = suspendCancellableCoroutine { cont ->
        val dto = FirebaseStrokeDto.fromDrawingStroke(stroke, turnId, "", seq)
        val ref = roomsRef.child(roomId).child("drawing").child(turnId).child("strokes").child(stroke.id)
        ref.setValue(dto) { error, _ ->
            if (error != null) {
                cont.resume(AppResult.Error(error.message))
            } else {
                cont.resume(AppResult.Success(Unit))
            }
        }
    }

    override suspend fun deleteStrokes(
        roomId: String,
        turnId: String,
        strokeIds: List<String>
    ): AppResult<Unit> = suspendCancellableCoroutine { cont ->
        if (strokeIds.isEmpty()) {
            cont.resume(AppResult.Success(Unit))
            return@suspendCancellableCoroutine
        }
        val updates = HashMap<String, Any>()
        for (id in strokeIds) {
            updates["$id/deleted"] = true
        }
        roomsRef.child(roomId).child("drawing").child(turnId).child("strokes").updateChildren(updates) { error, _ ->
            if (error != null) {
                cont.resume(AppResult.Error(error.message))
            } else {
                cont.resume(AppResult.Success(Unit))
            }
        }
    }

    override suspend fun clearDrawing(roomId: String, turnId: String): AppResult<Unit> = suspendCancellableCoroutine { cont ->
        val turnDrawingRef = roomsRef.child(roomId).child("drawing").child(turnId)
        turnDrawingRef.child("strokes").addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val updates = HashMap<String, Any>()
                for (child in snapshot.children) {
                    val key = child.key ?: continue
                    updates["strokes/$key/deleted"] = true
                }
                updates["clearSeq"] = ServerValue.TIMESTAMP
                turnDrawingRef.updateChildren(updates) { error, _ ->
                    if (error != null) {
                        cont.resume(AppResult.Error(error.message))
                    } else {
                        cont.resume(AppResult.Success(Unit))
                    }
                }
            }

            override fun onCancelled(error: DatabaseError) {
                cont.resume(AppResult.Error(error.message))
            }
        })
    }

    override suspend fun sendChatMessage(roomId: String, message: ChatMessage): AppResult<Unit> = suspendCancellableCoroutine { cont ->
        val msgRef = if (message.id.isNotBlank()) {
            roomsRef.child(roomId).child("chat").child(message.id)
        } else {
            roomsRef.child(roomId).child("chat").push()
        }
        val key = message.id.ifBlank { msgRef.key.orEmpty() }
        val dto = FirebaseChatMessageDto(
            id = key,
            senderId = message.senderId,
            senderName = message.senderName,
            text = message.text,
            timestamp = if (message.timestamp > 0) message.timestamp else System.currentTimeMillis(),
            type = message.type.name
        )
        msgRef.setValue(dto) { error, _ ->
            if (error != null) {
                cont.resume(AppResult.Error(error.message))
            } else {
                cont.resume(AppResult.Success(Unit))
            }
        }
    }

    override suspend fun submitGuess(
        roomId: String,
        player: Player,
        guessText: String
    ): AppResult<GuessResult> = suspendCancellableCoroutine { cont ->
        val trimmed = guessText.trim()
        if (trimmed.isEmpty() || trimmed.length > 100) {
            cont.resume(AppResult.Error("Invalid guess length"))
            return@suspendCancellableCoroutine
        }

        val gameStateRef = roomsRef.child(roomId).child("gameState")
        gameStateRef.addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val gameState = snapshot.getValue(FirebaseGameStateDto::class.java)
                if (gameState == null || gameState.phase != "DRAWING" || gameState.drawerId == player.id) {
                    sendChatAndResume(roomId, player, trimmed, ChatMessageType.CHAT, GuessResult.wrong(player.id, player.name, trimmed), cont)
                    return
                }

                val correctGuessers = gameState.correctGuessers
                if (correctGuessers.containsKey(player.id)) {
                    cont.resume(AppResult.Success(GuessResult.alreadyGuessed(player.id, player.name)))
                    return
                }

                val guessHash = DefaultWordBankDataSource.hashWord(trimmed)
                val isCorrect = guessHash.equals(gameState.wordHash, ignoreCase = true)

                if (isCorrect) {
                    val guessOrder = correctGuessers.size + 1
                    val pointsEarned = GameScoringEngine.calculateGuesserPoints(guessOrder)

                    val guesserRef = gameStateRef.child("correctGuessers").child(player.id)
                    guesserRef.setValue(ServerValue.TIMESTAMP) { guesserErr, _ ->
                        if (guesserErr != null) {
                            cont.resume(AppResult.Error(guesserErr.message))
                            return@setValue
                        }

                        val msgRef = roomsRef.child(roomId).child("chat").push()
                        val msgId = msgRef.key ?: "msg_${System.currentTimeMillis()}_${player.id}"
                        val chatDto = FirebaseChatMessageDto(
                            id = msgId,
                            senderId = player.id,
                            senderName = player.name,
                            text = "guessed the word!",
                            type = ChatMessageType.CORRECT_GUESS.name,
                            timestamp = System.currentTimeMillis()
                        )
                        msgRef.setValue(chatDto) { chatErr, _ ->
                            if (chatErr != null) {
                                Log.w(TAG, "Chat notification failed: ${chatErr.message}")
                            }
                            cont.resume(AppResult.Success(GuessResult.correct(player.id, player.name, pointsEarned, guessOrder)))
                        }
                    }
                } else {
                    sendChatAndResume(roomId, player, trimmed, ChatMessageType.CHAT, GuessResult.wrong(player.id, player.name, trimmed), cont)
                }
            }

            override fun onCancelled(error: DatabaseError) {
                cont.resume(AppResult.Error(error.message))
            }
        })
    }

    private fun sendChatAndResume(
        roomId: String,
        player: Player,
        text: String,
        type: ChatMessageType,
        result: GuessResult,
        cont: kotlinx.coroutines.CancellableContinuation<AppResult<GuessResult>>
    ) {
        val msgRef = roomsRef.child(roomId).child("chat").push()
        val msgId = msgRef.key ?: "msg_${System.currentTimeMillis()}_${player.id}"
        val chatDto = FirebaseChatMessageDto(
            id = msgId,
            senderId = player.id,
            senderName = player.name,
            text = text,
            type = type.name,
            timestamp = System.currentTimeMillis()
        )
        msgRef.setValue(chatDto) { error, _ ->
            if (error != null) {
                cont.resume(AppResult.Error(error.message))
            } else {
                cont.resume(AppResult.Success(result))
            }
        }
    }

    override suspend fun initializeGame(
        roomId: String,
        players: List<Player>,
        totalRounds: Int,
        drawTimeSeconds: Int,
        difficulty: WordDifficulty
    ): AppResult<Unit> = suspendCancellableCoroutine { cont ->
        if (players.size < 2) {
            cont.resume(AppResult.Error("Need at least 2 players to start game"))
            return@suspendCancellableCoroutine
        }

        val turnOrder = players.map { it.id }.sorted()
        val firstDrawerId = turnOrder.first()
        val turnId = "turn_1"
        val countdownDeadline = System.currentTimeMillis() + 5000L

        val gameStateDto = FirebaseGameStateDto(
            phase = GamePhase.COUNTDOWN.name,
            round = 1,
            totalRounds = totalRounds,
            turnNumber = 1,
            turnId = turnId,
            drawerId = firstDrawerId,
            turnDeadline = countdownDeadline,
            maskedWord = "",
            wordLength = 0,
            wordHash = "",
            revealedWord = null,
            correctGuessers = emptyMap(),
            turnOrder = turnOrder,
            clearSeq = 0L,
            scores = players.associate { it.id to 0 }
        )

        val updates = mapOf(
            "gameState" to gameStateDto,
            "status" to "IN_PROGRESS"
        )

        roomsRef.child(roomId).updateChildren(updates) { error, _ ->
            if (error != null) {
                cont.resume(AppResult.Error(error.message))
            } else {
                roomTimersRef.child(roomId).updateChildren(
                    mapOf(
                        "status" to "IN_PROGRESS",
                        "lastActivityAt" to ServerValue.TIMESTAMP
                    )
                )
                cont.resume(AppResult.Success(Unit))
            }
        }
    }

    override suspend fun startWordSelection(
        roomId: String,
        drawTimeSeconds: Int
    ): AppResult<Unit> = suspendCancellableCoroutine { cont ->
        val deadline = System.currentTimeMillis() + (drawTimeSeconds * 1000L)
        val gameStateRef = roomsRef.child(roomId).child("gameState")
        gameStateRef.child("phase").addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val currentPhase = snapshot.getValue(String::class.java)
                if (currentPhase == GamePhase.MATCH_RESULTS.name) {
                    cont.resume(AppResult.Error("Match already finished"))
                    return
                }
                val updates = mapOf<String, Any>(
                    "phase" to GamePhase.SELECTING_WORD.name,
                    "turnDeadline" to deadline
                )
                gameStateRef.updateChildren(updates) { error, _ ->
                    if (error != null) {
                        Log.e(TAG, "startWordSelection updateChildren failed: ${error.message}", error.toException())
                        cont.resume(AppResult.Error(error.message))
                    } else {
                        cont.resume(AppResult.Success(Unit))
                    }
                }
            }

            override fun onCancelled(error: DatabaseError) {
                Log.e(TAG, "startWordSelection phase read failed: ${error.message}", error.toException())
                cont.resume(AppResult.Error(error.message))
            }
        })
    }

    override suspend fun ensureDrawerSecret(
        roomId: String,
        turnId: String,
        drawerId: String,
        difficulty: WordDifficulty
    ): AppResult<Unit> = suspendCancellableCoroutine { cont ->
        val secretRef = secretsRef.child(roomId).child(drawerId)
        secretRef.addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val existing = snapshot.getValue(FirebaseDrawerSecretDto::class.java)
                val roomUsedSet = usedWordIdsByRoom.getOrPut(roomId) {
                    java.util.Collections.synchronizedSet(mutableSetOf())
                }
                existing?.wordChoices?.forEach { choice ->
                    if (choice.id.isNotBlank()) {
                        roomUsedSet.add(choice.id)
                    }
                }

                if (existing != null && existing.turnId == turnId && existing.wordChoices.isNotEmpty()) {
                    cont.resume(AppResult.Success(Unit))
                    return
                }

                val excludedIds = synchronized(roomUsedSet) { roomUsedSet.toSet() }
                val choices = wordBankDataSource.getChoices(
                    difficulty = difficulty,
                    count = 3,
                    excludeWordIds = excludedIds
                )
                choices.forEach { choice ->
                    if (choice.id.isNotBlank()) {
                        roomUsedSet.add(choice.id)
                    }
                }
                val secretDto = FirebaseDrawerSecretDto(
                    turnId = turnId,
                    drawerId = drawerId,
                    selectedWord = null,
                    wordChoices = choices.map { FirebaseWordChoiceDto(it.id, it.word, it.difficulty.name) }
                )
                secretRef.setValue(secretDto) { error, _ ->
                    if (error != null) {
                        cont.resume(AppResult.Error(error.message))
                    } else {
                        cont.resume(AppResult.Success(Unit))
                    }
                }
            }

            override fun onCancelled(error: DatabaseError) {
                cont.resume(AppResult.Error(error.message))
            }
        })
    }

    override suspend fun selectWord(
        roomId: String,
        drawerId: String,
        selectedWord: String,
        difficulty: WordDifficulty,
        drawTimeSeconds: Int
    ): AppResult<Unit> = suspendCancellableCoroutine { cont ->
        val upperWord = selectedWord.trim().uppercase()
        val masked = MaskedWord.fromWord(upperWord)
        val wordHash = DefaultWordBankDataSource.hashWord(upperWord)
        val deadline = System.currentTimeMillis() + (drawTimeSeconds * 1000L)

        // 1. Update drawer secret record (private to drawer)
        secretsRef.child(roomId).child(drawerId).child("selectedWord").setValue(upperWord)

        // 2. Update public game state via updateChildren (matches Firebase child security rules for drawer)
        val updates = mapOf<String, Any?>(
            "phase" to GamePhase.DRAWING.name,
            "maskedWord" to masked.hint,
            "wordLength" to upperWord.length,
            "wordHash" to wordHash,
            "turnDeadline" to deadline,
            "revealedWord" to null
        )

        roomsRef.child(roomId).child("gameState").updateChildren(updates) { error, _ ->
            if (error != null) {
                Log.e(TAG, "selectWord updateChildren failed: ${error.message}", error.toException())
                cont.resume(AppResult.Error(error.message))
            } else {
                cont.resume(AppResult.Success(Unit))
            }
        }

    }

    override suspend fun revealWord(
        roomId: String,
        turnId: String,
        word: String
    ): AppResult<Unit> = suspendCancellableCoroutine { cont ->
        val upperWord = word.trim().uppercase()
        if (upperWord.isEmpty()) {
            cont.resume(AppResult.Success(Unit))
            return@suspendCancellableCoroutine
        }
        val gameStateRef = roomsRef.child(roomId).child("gameState")
        gameStateRef.child("turnId").addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val activeTurnId = snapshot.getValue(String::class.java)
                if (activeTurnId != turnId) {
                    cont.resume(AppResult.Success(Unit))
                    return
                }
                gameStateRef.child("revealedWord").setValue(upperWord) { error, _ ->
                    if (error != null) {
                        cont.resume(AppResult.Error(error.message))
                    } else {
                        cont.resume(AppResult.Success(Unit))
                    }
                }
            }

            override fun onCancelled(error: DatabaseError) {
                cont.resume(AppResult.Error(error.message))
            }
        })
    }

    override suspend fun startRoundResults(
        roomId: String,
        durationSeconds: Int
    ): AppResult<Unit> = suspendCancellableCoroutine { cont ->
        val deadline = System.currentTimeMillis() + (durationSeconds * 1000L)
        val updates = mapOf<String, Any?>(
            "phase" to GamePhase.ROUND_RESULTS.name,
            "turnDeadline" to deadline
        )
        roomsRef.child(roomId).child("gameState").updateChildren(updates) { error, _ ->
            if (error != null) {
                Log.e(TAG, "startRoundResults updateChildren failed: ${error.message}", error.toException())
                cont.resume(AppResult.Error(error.message))
            } else {
                cont.resume(AppResult.Success(Unit))
            }
        }
    }

    override suspend fun endTurnAndAdvance(
        roomId: String,
        reason: String
    ): AppResult<Unit> = suspendCancellableCoroutine { cont ->
        val gameStateRef = roomsRef.child(roomId).child("gameState")
        gameStateRef.runTransaction(object : Transaction.Handler {
            override fun doTransaction(currentData: MutableData): Transaction.Result {
                if (currentData.value == null) {
                    // Initial optimistic pass with empty local cache: let Firebase fetch server data and retry
                    return Transaction.success(currentData)
                }
                val gameState = currentData.getValue(FirebaseGameStateDto::class.java)
                    ?: return Transaction.abort()

                if (gameState.phase == GamePhase.MATCH_RESULTS.name) {
                    return Transaction.abort()
                }

                if (reason == "INSUFFICIENT_PLAYERS") {
                    currentData.child("phase").value = GamePhase.MATCH_RESULTS.name
                    return Transaction.success(currentData)
                }

                val turnOrder = gameState.turnOrder
                if (turnOrder.size < 2) {
                    currentData.child("phase").value = GamePhase.MATCH_RESULTS.name
                    return Transaction.success(currentData)
                }

                // 1. Calculate turn points and update cumulative scores
                val currentScores = gameState.scores.toMutableMap()
                val sortedGuessers = gameState.correctGuessers.entries.sortedBy { it.value }
                sortedGuessers.forEachIndexed { index, entry ->
                    val guesserId = entry.key
                    val pts = GameScoringEngine.calculateGuesserPoints(index + 1)
                    currentScores[guesserId] = (currentScores[guesserId] ?: 0) + pts
                }
                val drawerPoints = GameScoringEngine.calculateDrawerPoints(sortedGuessers.size)
                if (gameState.drawerId.isNotBlank()) {
                    currentScores[gameState.drawerId] = (currentScores[gameState.drawerId] ?: 0) + drawerPoints
                }
                currentData.child("scores").value = currentScores

                val currentTurnNumber = gameState.turnNumber
                val currentRound = gameState.round
                val totalRounds = gameState.totalRounds

                val nextTurnNumber = currentTurnNumber + 1
                val isRoundOver = (currentTurnNumber % turnOrder.size) == 0
                val nextRound = if (isRoundOver) currentRound + 1 else currentRound

                if (nextRound > totalRounds) {
                    currentData.child("phase").value = GamePhase.MATCH_RESULTS.name
                    return Transaction.success(currentData)
                }

                val nextDrawerIndex = (nextTurnNumber - 1) % turnOrder.size
                val nextDrawerId = turnOrder[nextDrawerIndex]
                val nextTurnId = "turn_$nextTurnNumber"

                if (isRoundOver) {
                    // Next round 5-second countdown transition
                    currentData.child("phase").value = GamePhase.COUNTDOWN.name
                    currentData.child("round").value = nextRound
                    currentData.child("turnDeadline").value = System.currentTimeMillis() + 5000L
                } else {
                    // Next turn within same round: 5-second word selection
                    currentData.child("phase").value = GamePhase.SELECTING_WORD.name
                    currentData.child("round").value = currentRound
                    currentData.child("turnDeadline").value = System.currentTimeMillis() + SELECTION_WINDOW_MS
                }

                currentData.child("turnNumber").value = nextTurnNumber
                currentData.child("turnId").value = nextTurnId
                currentData.child("drawerId").value = nextDrawerId
                currentData.child("maskedWord").value = ""
                currentData.child("wordLength").value = 0
                currentData.child("wordHash").value = ""
                currentData.child("revealedWord").value = null
                currentData.child("correctGuessers").value = null

                return Transaction.success(currentData)
            }

            override fun onComplete(error: DatabaseError?, committed: Boolean, currentData: DataSnapshot?) {
                if (error != null) {
                    Log.e(TAG, "endTurnAndAdvance transaction failed: ${error.message}", error.toException())
                    cont.resume(AppResult.Error(error.message))
                } else if (!committed) {
                    cont.resume(AppResult.Error("Could not advance turn"))
                } else {
                    val phase = currentData?.child("phase")?.getValue(String::class.java)
                    if (phase == GamePhase.MATCH_RESULTS.name) {
                        roomsRef.child(roomId).child("status").setValue("FINISHED")
                        roomTimersRef.child(roomId).updateChildren(
                            mapOf(
                                "status" to "FINISHED",
                                "lastActivityAt" to ServerValue.TIMESTAMP
                            )
                        )
                    }
                    cont.resume(AppResult.Success(Unit))
                }
            }
        })
    }

    override suspend fun handlePlayerDeparture(
        roomId: String,
        departingPlayerId: String
    ): AppResult<Unit> = suspendCancellableCoroutine { cont ->
        val playerRef = roomsRef.child(roomId).child("players").child(departingPlayerId)
        val updates = mapOf<String, Any>(
            "isConnected" to false,
            "isDeparted" to true
        )
        playerRef.updateChildren(updates) { error, _ ->
            if (error != null) {
                cont.resume(AppResult.Error(error.message))
            } else {
                cont.resume(AppResult.Success(Unit))
            }
        }
    }

    override suspend fun cleanupGame(roomId: String): AppResult<Unit> = suspendCancellableCoroutine { cont ->
        secretsRef.child(roomId).removeValue()
        roomsRef.child(roomId).child("drawing").removeValue()
        roomsRef.child(roomId).child("gameState").removeValue { error, _ ->
            if (error != null) {
                cont.resume(AppResult.Error(error.message))
            } else {
                cont.resume(AppResult.Success(Unit))
            }
        }
    }

    override suspend fun votePlayAgain(roomId: String, player: Player, vote: Boolean): AppResult<Unit> {
        return submitPlayAgainVote(roomId, vote)
    }

    override suspend fun restartGame(
        roomId: String,
        players: List<Player>,
        totalRounds: Int,
        drawTimeSeconds: Int,
        difficulty: WordDifficulty
    ): AppResult<Unit> {
        return initializeGame(
            roomId = roomId,
            players = players,
            totalRounds = totalRounds,
            drawTimeSeconds = drawTimeSeconds,
            difficulty = difficulty
        )
    }

    override fun observeReplayVoting(roomId: String): Flow<ReplayVotingState?> = callbackFlow {
        val ref = roomsRef.child(roomId).child("replayVoting")
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (!snapshot.exists()) {
                    trySend(null)
                    return
                }
                try {
                    val dto = snapshot.getValue(FirebaseReplayVotingDto::class.java)
                    if (dto != null) {
                        trySend(
                            ReplayVotingState(
                                status = dto.status,
                                deadline = dto.deadline,
                                votes = dto.votes,
                                voteCount = dto.voteCount,
                                requiredMajority = dto.requiredMajority
                            )
                        )
                    } else {
                        trySend(null)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error parsing replayVoting snapshot", e)
                }
            }

            override fun onCancelled(error: DatabaseError) {
                close(error.toException())
            }
        }
        ref.addValueEventListener(listener)
        awaitClose { ref.removeEventListener(listener) }
    }

    override suspend fun submitPlayAgainVote(roomId: String, vote: Boolean): AppResult<Unit> = suspendCancellableCoroutine { cont ->
        val data = hashMapOf(
            "roomId" to roomId,
            "vote" to vote
        )
        functions.getHttpsCallable("submitPlayAgainVote")
            .call(data)
            .addOnSuccessListener {
                cont.resume(AppResult.Success(Unit))
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "submitPlayAgainVote failed", e)
                cont.resume(AppResult.Error(e.message ?: "Failed to submit vote"))
            }
    }

    override suspend fun finalizeReplaySession(roomId: String): AppResult<Unit> = suspendCancellableCoroutine { cont ->
        val data = hashMapOf(
            "roomId" to roomId
        )
        functions.getHttpsCallable("finalizeReplaySession")
            .call(data)
            .addOnSuccessListener {
                cont.resume(AppResult.Success(Unit))
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "finalizeReplaySession failed", e)
                cont.resume(AppResult.Error(e.message ?: "Failed to finalize session"))
            }
    }

    override suspend fun finalizeMatch(roomId: String): AppResult<Unit> = suspendCancellableCoroutine { cont ->
        val data = hashMapOf(
            "roomId" to roomId
        )
        functions.getHttpsCallable("finalizeMatchStats")
            .call(data)
            .addOnSuccessListener {
                cont.resume(AppResult.Success(Unit))
            }
            .addOnFailureListener { e ->
                Log.w(TAG, "finalizeMatch failed: ${e.message}", e)
                cont.resume(AppResult.Error(e.message ?: "Failed to finalize match"))
            }
    }
}
