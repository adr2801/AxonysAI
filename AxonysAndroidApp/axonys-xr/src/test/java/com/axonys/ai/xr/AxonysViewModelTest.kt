package com.axonys.ai.xr

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Tests de la machine d'états XR, sans matériel ni micro réel.
 *
 * Couvre le correctif Google Play « Tap Gestures » et les races d'état du
 * 9 décembre : l'état métier (écoute, traitement, permission, erreur) ne doit
 * jamais être écrasé par une annonce TTS, et répéter ne rejoue jamais un statut.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AxonysViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var audio: FakeAudioController
    private lateinit var voice: FakeVoiceController
    private lateinit var aiClient: FakeAiClient
    private lateinit var viewModel: AxonysViewModel

    @Before
    fun setUp() {
        audio = FakeAudioController()
        voice = FakeVoiceController()
        aiClient = FakeAiClient()
        viewModel = AxonysViewModel(aiClient, audio)
        viewModel.bindVoiceInterface(voice)
        viewModel.setRecordPermission(true)
    }

    @Test
    fun tapPendantTTS_arreteAudioSansFermerNiEcouter() {
        audio.setSpeakingForTest(true, "Le message en cours")

        assertEquals("Touchez pour arrêter", viewModel.tapLabel.value)

        viewModel.onTapGesture(hasRecordPermission = true) {
            fail("Aucune permission ne doit être demandée pendant l'audio")
        }

        assertEquals(1, audio.stopCount)
        assertEquals(0, voice.startCount)
        assertFalse(viewModel.isSpeaking.value)
        assertTrue(viewModel.state.value is XrState.Idle)
        assertEquals(
            "Audio arrêté. Touchez pour répéter.",
            (viewModel.state.value as XrState.Idle).status
        )
    }

    @Test
    fun tapPendantEcoute_coupeLeMicroSansRequeteIA() {
        viewModel.onTalkGesture(hasRecordPermission = true) {
            fail("Permission déjà accordée")
        }
        assertEquals(1, voice.startCount)
        assertTrue(viewModel.state.value is XrState.Listening)

        viewModel.onTapGesture(hasRecordPermission = true) {
            fail("Aucune demande de permission pendant l'écoute")
        }

        assertEquals(1, voice.stopCount)
        assertEquals(0, aiClient.calls)
        assertEquals("Micro coupé. Touchez pour répéter.", audio.lastSpokenText)
        assertTrue(viewModel.state.value is XrState.Idle)
    }

    @Test
    fun tapAuRepos_repeteLaDerniereReponseIA() = runTest {
        aiClient.response = "La réponse précédente"
        viewModel.onVoiceResult("Ma question")
        audio.completeSpeech()

        viewModel.onTapGesture(hasRecordPermission = true) {
            fail("Permission déjà accordée")
        }

        assertEquals("La réponse précédente", audio.lastSpokenText)
        assertTrue(viewModel.isSpeaking.value)
    }

    @Test
    fun tapApresCoupeMicro_repeteLaReponsePasLeStatut() = runTest {
        aiClient.response = "La réponse à répéter"
        viewModel.onVoiceResult("Ma question")
        audio.completeSpeech()

        viewModel.onTalkGesture(hasRecordPermission = true) {
            fail("Permission déjà accordée")
        }
        viewModel.onTapGesture(hasRecordPermission = true) {
            fail("Aucune permission pendant l'écoute")
        }
        assertEquals("Micro coupé. Touchez pour répéter.", audio.lastSpokenText)
        audio.completeSpeech()

        viewModel.onTapGesture(hasRecordPermission = true) {
            fail("Permission déjà accordée")
        }

        assertEquals("La réponse à répéter", audio.lastSpokenText)
    }

    @Test
    fun tapAuReposSansReponse_annonceLEtatPret() {
        viewModel.onTapGesture(hasRecordPermission = true) {
            fail("Permission déjà accordée")
        }

        assertTrue(audio.lastSpokenText.orEmpty().startsWith("Axonys est prêt"))
    }

    @Test
    fun tapSansPermission_annonceEtDemandeSansDemarrerLEcoute() {
        var permissionDemandee = false
        viewModel.setRecordPermission(false)

        viewModel.onTapGesture(hasRecordPermission = false) {
            permissionDemandee = true
        }

        assertTrue(permissionDemandee)
        assertEquals(0, voice.startCount)
        assertTrue(viewModel.state.value is XrState.PermissionNeeded)
        assertTrue(audio.lastSpokenText.orEmpty().contains("micro"))
    }

    @Test
    fun libelleInitialSansPermission_demandeAutorisation() {
        val sansPermission = AxonysViewModel(aiClient, audio)

        assertEquals("Touchez pour autoriser le micro", sansPermission.tapLabel.value)
        assertTrue(sansPermission.state.value is XrState.Idle)
    }

    @Test
    fun permissionRefusee_restePermissionNeededApresAnnonce() {
        viewModel.setRecordPermission(false)
        viewModel.onMicrophonePermissionDenied()

        assertTrue(viewModel.state.value is XrState.PermissionNeeded)
        audio.completeSpeech()

        assertEquals("Touchez pour autoriser le micro", viewModel.tapLabel.value)
        assertTrue(viewModel.state.value is XrState.PermissionNeeded)
        assertEquals("Touchez pour autoriser le micro", viewModel.tapLabel.value)
    }

    @Test
    fun tapPendantTraitement_annonceSansRelancerLaRequete() {
        aiClient.gate = CompletableDeferred()
        viewModel.onVoiceResult("Une question")
        assertTrue(viewModel.state.value is XrState.Processing)
        assertEquals(1, aiClient.calls)

        viewModel.onTapGesture(hasRecordPermission = true) {
            fail("Permission déjà accordée")
        }

        assertEquals(1, aiClient.calls)
        assertEquals("Je réfléchis.", audio.lastSpokenText)
        assertTrue(viewModel.state.value is XrState.Processing)
        assertEquals("Touchez pour arrêter", viewModel.tapLabel.value)
    }

    @Test
    fun doubleTapPendantAnnonce_resteProcessingEtParlerIndisponible() {
        aiClient.gate = CompletableDeferred()
        viewModel.onVoiceResult("Une question")

        viewModel.onTapGesture(hasRecordPermission = true) {}
        assertTrue(viewModel.isSpeaking.value)
        assertTrue(viewModel.state.value is XrState.Processing)

        viewModel.onTapGesture(hasRecordPermission = true) {}

        assertEquals(1, aiClient.calls)
        assertFalse(viewModel.isSpeaking.value)
        assertTrue(viewModel.state.value is XrState.Processing)
        assertTrue(viewModel.isProcessing.value)
        assertEquals("Je réfléchis…", viewModel.tapLabel.value)
    }

    @Test
    fun ttsIndisponible_erreurVisibleSansTapMuet() {
        audio.acceptSpeech = false

        viewModel.onTapGesture(hasRecordPermission = true) {
            fail("Permission déjà accordée")
        }

        assertTrue(viewModel.state.value is XrState.Error)
        assertTrue(
            (viewModel.state.value as XrState.Error).message.contains("synthèse vocale")
        )
        assertFalse(viewModel.isSpeaking.value)
        assertEquals("Touchez pour réessayer", viewModel.tapLabel.value)
    }

    @Test
    fun echecTTSApresReponseIA_erreurVisible() = runTest {
        aiClient.response = "Une réponse"
        audio.acceptSpeech = false

        viewModel.onVoiceResult("Ma question")

        assertTrue(viewModel.state.value is XrState.Error)
        assertTrue(
            (viewModel.state.value as XrState.Error).message.contains("synthèse vocale")
        )
    }

    @Test
    fun recognizerAbsent_pasEcouteFantome() {
        voice.available = false

        viewModel.onTalkGesture(hasRecordPermission = true) {
            fail("Permission déjà accordée")
        }

        assertEquals(0, voice.startCount)
        assertFalse(viewModel.isListening.value)
        assertTrue(viewModel.state.value is XrState.Error)
        assertTrue(
            (viewModel.state.value as XrState.Error).message.contains("reconnaissance vocale")
        )
    }

    @Test
    fun resultatVocalVide_annonceRienEntendu() {
        viewModel.onVoiceResult("")

        assertEquals(0, aiClient.calls)
        assertTrue(viewModel.state.value is XrState.Error)
        assertTrue(
            (viewModel.state.value as XrState.Error).message.contains("rien entendu")
        )
        assertTrue(audio.lastSpokenText.orEmpty().contains("rien entendu"))
    }

    @Test
    fun erreurMicro_neDeclenchePasDeReponseIA() {
        viewModel.onVoiceError(7)

        assertEquals(0, aiClient.calls)
        assertTrue(viewModel.state.value is XrState.Error)
        audio.completeSpeech()
        assertEquals("Touchez pour réessayer", viewModel.tapLabel.value)
    }

    @Test
    fun parlerSansPermission_neDemarrePasLEcoute() {
        var permissionDemandee = false
        viewModel.setRecordPermission(false)

        viewModel.onTalkGesture(hasRecordPermission = false) {
            permissionDemandee = true
        }

        assertTrue(permissionDemandee)
        assertEquals(0, voice.startCount)
        assertTrue(viewModel.state.value is XrState.PermissionNeeded)
    }

    @Test
    fun permissionAccordee_annonceSansDemarrerLEcouteSurprise() {
        viewModel.onMicrophonePermissionGranted()

        assertEquals(0, voice.startCount)
        assertTrue(audio.lastSpokenText.orEmpty().startsWith("Micro autorisé"))
    }

    @Test
    fun resultatVocal_declencheLaReponseEtLaLecture() = runTest {
        aiClient.response = "Voici la réponse"

        viewModel.onVoiceResult("Ma question")

        assertEquals(1, aiClient.calls)
        assertEquals("Voici la réponse", audio.lastSpokenText)
        assertTrue(viewModel.isSpeaking.value)
        assertTrue(viewModel.state.value is XrState.Idle)
    }

    @Test
    fun reponseIAVide_erreurVisible() = runTest {
        aiClient.response = "   "

        viewModel.onVoiceResult("Ma question")

        assertTrue(viewModel.state.value is XrState.Error)
        assertTrue(
            (viewModel.state.value as XrState.Error).message.contains("pas de réponse")
        )
    }

    private class FakeAudioController : AudioController {
        private val speaking = MutableStateFlow(false)
        override val isSpeaking: StateFlow<Boolean> = speaking

        override var lastSpokenText: String? = null

        var stopCount = 0
        var speakCount = 0
        var acceptSpeech = true

        override fun speak(text: String): Boolean {
            if (!acceptSpeech) return false
            speakCount++
            lastSpokenText = text
            speaking.value = true
            return true
        }

        override fun stopSpeaking() {
            stopCount++
            speaking.value = false
        }

        fun completeSpeech() {
            speaking.value = false
        }

        fun setSpeakingForTest(speaking: Boolean, text: String?) {
            lastSpokenText = text
            this.speaking.value = speaking
        }
    }

    private class FakeVoiceController : VoiceController {
        private val listening = MutableStateFlow(false)
        override val isListening: StateFlow<Boolean> = listening

        var available = true
        override val isAvailable: Boolean
            get() = available

        var startCount = 0
        var stopCount = 0

        override fun startListening(): Boolean {
            if (!available) return false
            startCount++
            listening.value = true
            return true
        }

        override fun stopListening() {
            stopCount++
            listening.value = false
        }
    }

    private class FakeAiClient : AiClient {
        var calls = 0
        var response = "Réponse de test"
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun getResponse(message: String): String {
            calls++
            gate?.await()
            return response
        }
    }
}
