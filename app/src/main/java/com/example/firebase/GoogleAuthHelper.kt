package com.example.firebase

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetCredentialResponse
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import java.security.MessageDigest
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

sealed class GoogleSignInOutcome {
    data class Success(val user: FirebaseUser) : GoogleSignInOutcome()
    data object Cancelled : GoogleSignInOutcome()
    data object NoSavedAccount : GoogleSignInOutcome()
    data class Error(
        val message: String,
        val apkSha1: String? = null
    ) : GoogleSignInOutcome()
}

/**
 * Google Sign-In via Jetpack Credential Manager + Firebase Auth.
 * Strictly separates GetGoogleIdOption (silent auto sign-in) and GetSignInWithGoogleOption
 * (interactive button) into single-option GetCredentialRequest calls.
 */
object GoogleAuthHelper {

    private const val TAG = "Auth"

    @SuppressLint("DiscouragedApi")
    private fun resolveWebClientId(context: Context): String? {
        val resId = context.resources.getIdentifier(
            "default_web_client_id",
            "string",
            context.packageName
        )
        if (resId == 0) return null
        return runCatching { context.getString(resId) }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
    }

    /**
     * Reads the current APK's signing certificate SHA-1 so configuration/signature mismatches
     * (e.g. a GitHub Actions APK signed with a temporary keystore) can be diagnosed immediately
     * instead of silently looping back to the login screen.
     */
    @Suppress("DEPRECATION")
    fun getInstalledApkSha1(context: Context): String? {
        return runCatching {
            val pm = context.packageManager
            val certBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = pm.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNING_CERTIFICATES
                )
                val signingInfo = info.signingInfo
                val sig = if (signingInfo?.hasMultipleSigners() == true) {
                    signingInfo.apkContentsSigners.firstOrNull()
                } else {
                    signingInfo?.signingCertificateHistory?.firstOrNull()
                }
                sig?.toByteArray()
            } else {
                val info = pm.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNATURES
                )
                info.signatures?.firstOrNull()?.toByteArray()
            } ?: return null

            val digest = MessageDigest.getInstance("SHA-1").digest(certBytes)
            digest.joinToString(separator = ":") { b ->
                String.format(Locale.US, "%02X", b)
            }
        }.getOrNull()
    }

    suspend fun attemptAutoSignIn(activity: Activity): GoogleSignInOutcome {
        if (FirebaseApp.getApps(activity).isEmpty()) {
            return GoogleSignInOutcome.NoSavedAccount
        }
        val webClientId = resolveWebClientId(activity)
            ?: return GoogleSignInOutcome.NoSavedAccount
        val credentialManager = CredentialManager.create(activity)
        val autoOption = GetGoogleIdOption.Builder()
            .setServerClientId(webClientId)
            .setFilterByAuthorizedAccounts(true)
            .setAutoSelectEnabled(true)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(autoOption)
            .build()

        return try {
            val result = credentialManager.getCredential(activity, request)
            signInWithCredentialResult(activity, result)
        } catch (e: CancellationException) {
            throw e
        } catch (_: NoCredentialException) {
            GoogleSignInOutcome.NoSavedAccount
        } catch (e: GetCredentialCancellationException) {
            Log.w(TAG, "Auto Google Sign-In cancelled: ${e.message}")
            GoogleSignInOutcome.Cancelled
        } catch (e: GetCredentialException) {
            Log.w(TAG, "Auto Google Sign-In unavailable (${e.type}): ${e.message}")
            GoogleSignInOutcome.NoSavedAccount
        } catch (e: Exception) {
            Log.w(TAG, "Auto Google Sign-In failed", e)
            GoogleSignInOutcome.NoSavedAccount
        }
    }

    suspend fun onGoogleSignInClicked(activity: Activity): GoogleSignInOutcome {
        if (FirebaseApp.getApps(activity).isEmpty()) {
            return GoogleSignInOutcome.Error(
                message = "Configuração Firebase (google-services.json) ausente neste build. Adicione o segredo GOOGLE_SERVICES_JSON no GitHub Actions."
            )
        }
        val webClientId = resolveWebClientId(activity) ?: return GoogleSignInOutcome.Error(
            message = "Configuração do Login Google (default_web_client_id) ausente neste build. Verifique o google-services.json."
        )
        val credentialManager = CredentialManager.create(activity)
        val signInOption = GetSignInWithGoogleOption.Builder(webClientId)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        return try {
            val result = credentialManager.getCredential(activity, request)
            signInWithCredentialResult(activity, result)
        } catch (e: CancellationException) {
            throw e
        } catch (e: GetCredentialCancellationException) {
            val rawMsg = e.message.orEmpty()
            Log.w(TAG, "Google Sign-In cancelled/rejected: $rawMsg", e)
            val looksLikeConfigOrReauthFailure = rawMsg.contains("16") ||
                rawMsg.contains("reauth", ignoreCase = true) ||
                rawMsg.contains("developer", ignoreCase = true) ||
                rawMsg.contains("28436") ||
                rawMsg.contains("10:") ||
                rawMsg.contains("signature", ignoreCase = true)
            if (looksLikeConfigOrReauthFailure) {
                val sha1 = getInstalledApkSha1(activity)
                GoogleSignInOutcome.Error(
                    message = "O Google recusou a assinatura (SHA-1) deste APK ($rawMsg). Cadastre o SHA-1 abaixo no Firebase Console (projeto gen-lang-client-0846007446) ou adicione o segredo DEBUG_KEYSTORE_BASE64 no GitHub.",
                    apkSha1 = sha1
                )
            } else {
                GoogleSignInOutcome.Cancelled
            }
        } catch (e: NoCredentialException) {
            Log.w(TAG, "No Google accounts available on device", e)
            GoogleSignInOutcome.Error(
                message = "Nenhuma conta Google disponível neste aparelho. Verifique sua conta Google nas Configurações do Android.",
                apkSha1 = getInstalledApkSha1(activity)
            )
        } catch (e: GetCredentialException) {
            val rawMsg = e.message.orEmpty()
            Log.e(TAG, "Google Sign-In failed: ${e.type} - $rawMsg", e)
            GoogleSignInOutcome.Error(
                message = "Falha no login Google (${rawMsg.ifBlank { e.type }}). Se este APK foi gerado no GitHub, verifique se o SHA-1 abaixo está cadastrado no Firebase Console.",
                apkSha1 = getInstalledApkSha1(activity)
            )
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected error during Google Sign-In", e)
            GoogleSignInOutcome.Error(
                message = "Erro ao autenticar com o Google: ${e.localizedMessage ?: "tente novamente"}",
                apkSha1 = getInstalledApkSha1(activity)
            )
        }
    }

    private suspend fun signInWithCredentialResult(
        context: Context,
        result: GetCredentialResponse
    ): GoogleSignInOutcome {
        val credential = result.credential
        if (credential is CustomCredential &&
            credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(credential.data)
            val firebaseCredential = GoogleAuthProvider.getCredential(
                googleIdTokenCredential.idToken,
                null
            )
            val authResult = Firebase.auth.signInWithCredential(firebaseCredential).await()
            val user = authResult.user
            return if (user != null) {
                GoogleSignInOutcome.Success(user)
            } else {
                GoogleSignInOutcome.Error(
                    message = "Sessão Google indisponível após autenticação.",
                    apkSha1 = getInstalledApkSha1(context)
                )
            }
        }
        return GoogleSignInOutcome.Error("Tipo de credencial Google não suportado.")
    }

    suspend fun signOut(context: Context) {
        withContext(NonCancellable) {
            try {
                CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w(TAG, "Failed to clear CredentialManager state during signOut", e)
            }
            if (FirebaseApp.getApps(context).isNotEmpty()) {
                Firebase.auth.signOut()
            }
        }
    }
}
