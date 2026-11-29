package ir.ferestak.app

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import ir.ferestak.app.core.model.ContentCategory
import ir.ferestak.app.session.TransferSessionManager
import ir.ferestak.app.ui.FerestakApp
import ir.ferestak.app.ui.theme.FerestakTheme

class MainActivity : FragmentActivity() {

    private lateinit var sessionManager: TransferSessionManager

    private val openMultipleDocuments = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            sessionManager.addUris(uris, overrideMime = null)
        }
    }

    private val pickContactLauncher = registerForActivityResult(
        ActivityResultContracts.PickContact()
    ) { uri: Uri? ->
        if (uri != null) {
            sessionManager.addContactAsVcf(uri)
        }
    }

    private val contactsPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            pickContactLauncher.launch(ContactsContract.Contacts.CONTENT_URI)
        } else {
            Toast.makeText(this, "مجوز دسترسی به مخاطب رد شد", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sessionManager = TransferSessionManager(applicationContext)

        setContent {
            FerestakTheme {
                FerestakApp(
                    sessionManager = sessionManager,
                    onRequestCategoryPick = { category -> handleCategorySelection(category) },
                    onStartWithBiometric = { authenticateAndStartSession() },
                    onOpenNetworkSettings = {
                        startActivity(ir.ferestak.app.network.LocalNetworkManager(this).hotspotSettingsIntent())
                    }
                )
            }
        }
    }

    private fun handleCategorySelection(category: ContentCategory) {
        when (category) {
            ContentCategory.CONTACTS -> {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
                    pickContactLauncher.launch(ContactsContract.Contacts.CONTENT_URI)
                } else {
                    contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
                }
            }
            else -> {
                openMultipleDocuments.launch(category.mimeFilter)
            }
        }
    }

    private fun authenticateAndStartSession() {
        val biometricManager = BiometricManager.from(this)
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL

        val canAuth = biometricManager.canAuthenticate(authenticators)
        if (canAuth != BiometricManager.BIOMETRIC_SUCCESS) {
            Toast.makeText(
                this,
                "برای شروع نشست امن، ابتدا قفل دستگاه یا احراز هویت بیومتریک را فعال کنید.",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    sessionManager.startSession()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    Toast.makeText(this@MainActivity, errString, Toast.LENGTH_SHORT).show()
                }
            }
        )

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(getString(R.string.biometric_title))
            .setSubtitle(getString(R.string.biometric_subtitle))
            .setAllowedAuthenticators(authenticators)
            .build()

        prompt.authenticate(promptInfo)
    }

    override fun onDestroy() {
        if (isFinishing) {
            sessionManager.stopSession(keepItems = true, finalPhase = ir.ferestak.app.core.model.SessionPhase.STOPPED)
        }
        super.onDestroy()
    }
}
