package com.nijoush.app

import android.app.Application
import com.nijoush.app.data.ai.LiteRtSlmManager
import com.nijoush.app.data.ai.MlKitOcrRouter
import com.nijoush.app.data.local.DrugDatabaseHelper
import com.nijoush.app.data.local.ReconciliationSessionStore
import com.nijoush.app.data.remote.GcpCloudBoostClient
import com.nijoush.app.domain.engine.MolecularDiffEngine
import com.nijoush.app.export.NabhPdfGenerator
import com.nijoush.app.export.VernacularAudioSpeaker

class NijoushApp : Application() {

    lateinit var drugDatabaseHelper: DrugDatabaseHelper
        private set

    lateinit var sessionStore: ReconciliationSessionStore
        private set

    lateinit var diffEngine: MolecularDiffEngine
        private set

    lateinit var ocrRouter: MlKitOcrRouter
        private set

    lateinit var slmManager: LiteRtSlmManager
        private set

    lateinit var cloudBoostClient: GcpCloudBoostClient
        private set

    lateinit var pdfGenerator: NabhPdfGenerator
        private set

    lateinit var audioSpeaker: VernacularAudioSpeaker
        private set

    override fun onCreate() {
        super.onCreate()
        drugDatabaseHelper = DrugDatabaseHelper(this)
        sessionStore = ReconciliationSessionStore(this)
        val rules = sessionStore.loadTier1SafetyRules()
        diffEngine = MolecularDiffEngine(drugDatabaseHelper, rules)
        ocrRouter = MlKitOcrRouter()
        slmManager = LiteRtSlmManager(this)
        cloudBoostClient = GcpCloudBoostClient(BuildConfig.CLOUD_BOOST_BASE_URL)
        pdfGenerator = NabhPdfGenerator(this)
        audioSpeaker = VernacularAudioSpeaker(this, cloudBoostClient)
    }

    override fun onTerminate() {
        slmManager.close()
        audioSpeaker.close()
        drugDatabaseHelper.close()
        super.onTerminate()
    }
}
