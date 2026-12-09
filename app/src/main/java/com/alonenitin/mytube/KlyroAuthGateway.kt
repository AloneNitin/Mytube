package com.alonenitin.mytube

import android.app.Activity
import com.google.firebase.auth.AuthCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import com.google.firebase.auth.GoogleAuthProvider
import java.util.concurrent.TimeUnit

/**
 * Native Firebase Authentication entry points for Klyro.
 *
 * UI code owns presentation and must retain the verification ID securely for
 * the duration of the OTP flow. This class never writes profile documents.
 */
internal class KlyroAuthGateway(
    private val auth: FirebaseAuth
) {
    fun currentUser() = auth.currentUser

    fun signOut() = auth.signOut()

    fun signInWithGoogleIdToken(
        idToken: String,
        onComplete: (Boolean, String?) -> Unit
    ) {
        if (idToken.isBlank()) {
            onComplete(false, "Google sign-in did not return an ID token.")
            return
        }
        val credential = GoogleAuthProvider.getCredential(idToken, null)
        signInWithCredential(credential, onComplete)
    }

    fun signInWithPhoneCredential(
        verificationId: String,
        smsCode: String,
        onComplete: (Boolean, String?) -> Unit
    ) {
        if (verificationId.isBlank() || smsCode.isBlank()) {
            onComplete(false, "Enter the verification code sent to your phone.")
            return
        }
        val credential = PhoneAuthProvider.getCredential(verificationId, smsCode)
        signInWithCredential(credential, onComplete)
    }

    /**
     * Starts native SMS verification. Invalid input is reported to the caller
     * instead of throwing, so a sign-in screen can show an inline validation error.
     *
     * @return true when the verification request was submitted to Firebase.
     */
    fun requestPhoneCode(
        activity: Activity,
        phoneNumber: String,
        callbacks: PhoneAuthProvider.OnVerificationStateChangedCallbacks,
        onInvalidNumber: (String) -> Unit = {}
    ): Boolean {
        if (!KlyroPhoneNumberPolicy.isValidE164(phoneNumber)) {
            onInvalidNumber("Enter a phone number in international format, including country code.")
            return false
        }
        val options = PhoneAuthOptions.newBuilder(auth)
            .setPhoneNumber(phoneNumber)
            .setTimeout(60L, TimeUnit.SECONDS)
            .setActivity(activity)
            .setCallbacks(callbacks)
            .build()
        PhoneAuthProvider.verifyPhoneNumber(options)
        return true
    }

    private fun signInWithCredential(
        credential: AuthCredential,
        onComplete: (Boolean, String?) -> Unit
    ) {
        auth.signInWithCredential(credential)
            .addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    onComplete(true, null)
                } else {
                    onComplete(false, task.exception?.localizedMessage ?: "Firebase sign-in failed.")
                }
            }
    }
}
