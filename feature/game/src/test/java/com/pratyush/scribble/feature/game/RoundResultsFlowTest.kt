package com.pratyush.scribble.feature.game

import android.content.Context
import androidx.lifecycle.ViewModelStore
import com.pratyush.scribble.core.common.result.AppResult
import com.pratyush.scribble.core.model.AvatarId
import com.pratyush.scribble.core.model.GamePhase
import com.pratyush.scribble.core.model.Player
import com.pratyush.scribble.core.model.Room
import com.pratyush.scribble.core.model.RoomCode
import com.pratyush.scribble.core.model.RoomSettings
import com.pratyush.scribble.core.model.UserProfile
import com.pratyush.scribble.core.model.WordDifficulty
import com.pratyush.scribble.core.network.repository.FakeGameRepository
import com.pratyush.scribble.core.network.repository.RoomRepository
import com.pratyush.scribble.feature.auth.domain.repository.AuthRepository
import com.pratyush.scribble.feature.game.presentation.viewmodel.GameViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RoundResultsFlowTest {

    private val testDispatcher = StandardTestDispatcher()

    private val roomId = "room_ABCD"
    private val roomCode = "ABCD"
    private val hostPlayer = Player("p1", "Alice", AvatarId.CAT, isHost = true, score = 0)
    private val drawerPlayer = Player("p2", "Bob", AvatarId.DOG, isHost = false, score = 0)
    private val guesserPlayer = Player("p3", "Charlie", AvatarId.FOX, isHost = false, score = 0)

    private lateinit var gameRepository: FakeGameRepository
    private lateinit var roomRepository: StubRoomRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        gameRepository = FakeGameRepository()
        roomRepository = StubRoomRepository(
            Room(
                id = roomId,
                code = RoomCode(roomCode),
                hostId = hostPlayer.id,
                players = listOf(hostPlayer, drawerPlayer, guesserPlayer),
                settings = RoomSettings(rounds = 3, drawTimeSeconds = 60, wordDifficulty = WordDifficulty.MEDIUM),
                phase = GamePhase.COUNTDOWN
            )
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `all guessed transitions to ROUND_RESULTS, reveals word to all without chat message, even when drawer is not host`() = runTest {
        val store = ViewModelStore()
        val hostVm = GameViewModel(
            roomCode = roomCode,
            initialIsDrawer = false,
            authRepository = StubAuthRepository(UserProfile(hostPlayer.id, hostPlayer.name, avatarId = hostPlayer.avatarId)),
            roomRepository = roomRepository,
            gameRepository = gameRepository
        )
        val drawerVm = GameViewModel(
            roomCode = roomCode,
            initialIsDrawer = true,
            authRepository = StubAuthRepository(UserProfile(drawerPlayer.id, drawerPlayer.name, avatarId = drawerPlayer.avatarId)),
            roomRepository = roomRepository,
            gameRepository = gameRepository
        )
        val guesserVm = GameViewModel(
            roomCode = roomCode,
            initialIsDrawer = false,
            authRepository = StubAuthRepository(UserProfile(guesserPlayer.id, guesserPlayer.name, avatarId = guesserPlayer.avatarId)),
            roomRepository = roomRepository,
            gameRepository = gameRepository
        )
        store.put("host", hostVm)
        store.put("drawer", drawerVm)
        store.put("guesser", guesserVm)

        runCurrent()

        // Advance past initial COUNTDOWN -> SELECTING_WORD
        gameRepository.startWordSelection(roomId, 10)
        runCurrent()

        // Advance to turn_2 where p2 (non-host) is drawer
        gameRepository.endTurnAndAdvance(roomId, "TEST_SETUP")
        runCurrent()
        assertEquals("p2", gameRepository.observeGameState(roomId).first()?.drawerId)

        // Non-host drawer selects a word
        drawerVm.onWordSelected("ELEPHANT")
        runCurrent()
        assertEquals(GamePhase.DRAWING, hostVm.gameUiState.value.phase)
        assertEquals(GamePhase.DRAWING, guesserVm.gameUiState.value.phase)

        // Both eligible guessers (host p1 and guesser p3) guess correctly
        gameRepository.submitGuess(roomId, hostPlayer, "ELEPHANT")
        gameRepository.submitGuess(roomId, guesserPlayer, "ELEPHANT")
        runCurrent()

        // Host transitions to ROUND_RESULTS; non-host drawer publishes revealedWord
        assertEquals(GamePhase.ROUND_RESULTS, hostVm.gameUiState.value.phase)
        assertEquals(GamePhase.ROUND_RESULTS, drawerVm.gameUiState.value.phase)
        assertEquals(GamePhase.ROUND_RESULTS, guesserVm.gameUiState.value.phase)

        // All players see the revealed word simultaneously
        assertEquals("ELEPHANT", hostVm.gameUiState.value.displayedWord)
        assertEquals("ELEPHANT", drawerVm.gameUiState.value.displayedWord)
        assertEquals("ELEPHANT", guesserVm.gameUiState.value.displayedWord)
        assertEquals(2, guesserVm.gameUiState.value.correctGuessCount)
        assertEquals(2, guesserVm.gameUiState.value.totalGuesserCount)

        // No "The word was:" chat message was posted
        val chat = gameRepository.observeChatMessages(roomId).first()
        assertFalse(chat.any { it.text.contains("The word was:", ignoreCase = true) })

        // After ROUND_RESULTS window (6s), host advances to next turn
        advanceTimeBy(6_500L)
        runCurrent()
        assertEquals(GamePhase.SELECTING_WORD, hostVm.gameUiState.value.phase)
        assertEquals("p3", gameRepository.observeGameState(roomId).first()?.drawerId)

        store.clear()
    }

    private class StubAuthRepository(user: UserProfile) : AuthRepository {
        override val currentUser: StateFlow<UserProfile?> = MutableStateFlow(user)
        override suspend fun signInWithGoogle(): AppResult<UserProfile> = AppResult.Error("Not implemented")
        override suspend fun signInAsGuest(displayName: String): AppResult<UserProfile> = AppResult.Error("Not implemented")
        override suspend fun signOut(): AppResult<Unit> = AppResult.Success(Unit)
        override suspend fun getIdToken(forceRefresh: Boolean): AppResult<String> = AppResult.Success("token")
    }

    private class StubRoomRepository(initialRoom: Room) : RoomRepository {
        private val roomFlow = MutableStateFlow<Room?>(initialRoom)
        override suspend fun createRoom(host: Player, settings: RoomSettings): AppResult<Room> = AppResult.Success(roomFlow.value!!)
        override suspend fun joinRoom(roomCode: String, player: Player): AppResult<Room> = AppResult.Success(roomFlow.value!!)
        override suspend fun resolveRoomId(roomCode: String): String = roomFlow.value!!.id
        override fun observeRoom(roomId: String): Flow<Room?> = roomFlow
        override suspend fun leaveRoom(roomId: String, playerId: String): AppResult<Unit> = AppResult.Success(Unit)
        override suspend fun updateSettings(roomId: String, requesterId: String, settings: RoomSettings): AppResult<Unit> = AppResult.Success(Unit)
        override suspend fun updatePlayerAvatar(roomId: String, playerId: String, avatarId: AvatarId): AppResult<Unit> = AppResult.Success(Unit)
        override suspend fun startGame(roomId: String, requesterId: String): AppResult<Unit> = AppResult.Success(Unit)
        override fun registerPresence(roomId: String, playerId: String) = Unit
        override suspend fun closeAndCleanupRoom(roomId: String, roomCode: String): AppResult<Unit> = AppResult.Success(Unit)
    }
}
