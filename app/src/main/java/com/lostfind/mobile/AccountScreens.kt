package com.lostfind.mobile

import android.text.InputType
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.UserProfileChangeRequest
import kotlinx.coroutines.tasks.await

private const val EMAIL = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
private const val PASSWORD = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD

internal fun MainActivity.login() {
    screen(tabs = false)
    val hero = card(color = pale)
    title(hero, tr("Eşyanı bul.", "Find what you lost."), tr(
        "Kayıp veya bulunan eşyaları paylaş. Sahibine güvenle ulaştır.",
        "Share lost or found items and return them safely."
    ))
    val box = card()
    box.place(text(tr("Giriş yap", "Sign in"), 21f, bold = true))
    val email = field(box, tr("E-posta", "Email"), type = EMAIL)
    val password = field(box, tr("Şifre", "Password"), type = PASSWORD)
    box.place(button(tr("Giriş yap", "Sign in")) {
        task {
            auth.signInWithEmailAndPassword(email.value(), password.text.toString()).await()
            openAccount()
        }
    }, 16)
    box.place(button(tr("Hesap oluştur", "Create account"), false) { register() }, 8)
    box.place(button(tr("Şifremi unuttum", "Forgot password"), false) {
        task { resetPassword(email.value()) }
    }, 8)
}

private fun MainActivity.register() {
    screen(previous = { login() }, tabs = false)
    title(content, tr("Hesap oluştur", "Create account"))
    val box = card()
    val name = field(box, tr("Ad ve soyad", "Full name"), max = 100)
    val email = field(box, tr("E-posta", "Email"), max = 160, type = EMAIL)
    val password = field(box, tr("Şifre · en az 6 karakter", "Password · at least 6 characters"), type = PASSWORD)
    box.place(button(tr("Kayıt ol", "Register")) {
        task {
            val fullName = name.value()
            if (fullName.split(Regex("\\s+")).size < 2 || password.text.length < 6) {
                invalid("Ad, soyad ve en az 6 karakterli şifre girin.", "Enter a full name and a password with at least 6 characters.")
            }
            val user = auth.createUserWithEmailAndPassword(email.value(), password.text.toString()).await().user
                ?: error("auth")
            user.updateProfile(UserProfileChangeRequest.Builder().setDisplayName(fullName).build()).await()
            openAccount()
        }
    }, 16)
}

internal fun MainActivity.session() {
    screen(tabs = false)
    title(content, tr("Oturum açılıyor", "Opening your account"))
    content.place(button(tr("Tekrar dene", "Retry")) { session() }, 14)
    content.place(button(tr("Çıkış", "Sign out"), false) { signOut() }, 8)
    task { openAccount() }
}

private suspend fun MainActivity.openAccount() {
    val user = auth.currentUser ?: return login()
    user.reload().await()
    user.getIdToken(true).await()
    val profile = db.collection("users").document(user.uid)
    val account = profile.get().await()
    val email = user.email.orEmpty()
    if (!account.exists()) {
        val name = user.displayName.orEmpty()
        if (name.isBlank()) return finishRegistration(email)
        profile.set(mapOf("name" to name, "email" to email, "role" to "USER", "status" to "ACTIVE")).await()
        isAdmin = false
        posts()
        return
    }
    if (account.string("email") != email) profile.update("email", email).await()
    isAdmin = account.string("role") == "ADMIN"
    if (account.string("status") == "ACTIVE") posts() else inactive(account.string("status"))
}

private fun MainActivity.finishRegistration(email: String) {
    screen(tabs = false)
    title(content, tr("Profilini tamamla", "Complete your profile"))
    val name = field(content, tr("Ad ve soyad", "Full name"), max = 100)
    content.place(button(tr("Kaydet", "Save")) {
        task {
            if (name.value().split(Regex("\\s+")).size < 2) {
                invalid("Ad ve soyad girin.", "Enter your full name.")
            }
            db.collection("users").document(uid).set(mapOf(
                "name" to name.value(), "email" to email, "role" to "USER", "status" to "ACTIVE"
            )).await()
            posts()
        }
    }, 12)
    content.place(button(tr("Çıkış", "Sign out"), false) { signOut() }, 8)
}

private fun MainActivity.inactive(status: String) {
    screen(tabs = false)
    title(content, tr("Hesap etkin değil", "Account inactive"), if (status == "PAUSED")
        tr("İstersen hesabını yeniden açabilirsin.", "You can reactivate your account.")
    else tr("Bu hesapla şu anda işlem yapılamaz.", "This account cannot perform actions right now."))
    if (status == "PAUSED") content.place(button(tr("Hesabı yeniden aç", "Reactivate account")) {
        task {
            call("changeStatus", "action" to "resume")
            posts()
        }
    }, 14)
    content.place(button(tr("Çıkış", "Sign out"), false) { signOut() }, 8)
}

internal fun MainActivity.profile() {
    screen("profile")
    title(content, tr("Profil", "Profile"))
    val version = version
    load {
        val profile = db.collection("users").document(uid)
        val user = profile.get().await()
        if (version != this.version) return@load
        val box = card()
        box.place(text(if (isAdmin) tr("Yönetici", "Administrator") else tr("Kullanıcı", "User"), 13f, green, true))
        val name = field(box, tr("Ad ve soyad", "Full name"), user.string("name"), 100)
        val email = field(box, tr("E-posta", "Email"), auth.currentUser?.email.orEmpty(), 160, EMAIL)
        box.place(button(tr("Profili kaydet", "Save profile")) {
            task {
                if (name.value().split(Regex("\\s+")).size < 2) invalid("Ad ve soyad girin.", "Enter your full name.")
                val current = auth.currentUser ?: error("auth")
                val emailChanged = email.value() != current.email
                if (emailChanged) current.verifyBeforeUpdateEmail(email.value()).await()
                profile.update("name", name.value()).await()
                info(if (emailChanged)
                    tr("Yeni adresinize doğrulama bağlantısı gönderildi.", "A verification link was sent to your new email.")
                else tr("Profil güncellendi.", "Profile updated."))
            }
        }, 14)
        box.place(button(tr("Şifreyi değiştir", "Change password"), false) { changePassword() }, 8)
        box.place(button(tr("Şifre sıfırlama bağlantısı", "Send password reset link"), false) {
            task { resetPassword(auth.currentUser?.email.orEmpty()) }
        }, 8)
        val settings = card()
        settings.place(button(tr("English", "Türkçe"), false) { alternateLanguage { profile() } })
        if (isAdmin) settings.place(button(tr("Yönetim paneli", "Admin panel")) { admin() }, 8)
        settings.place(button(tr("Hesabı geçici kapat", "Pause account"), false) {
            confirm(tr("Hesabını geçici kapatmak istiyor musun?", "Temporarily pause your account?")) {
                task {
                    call("changeStatus", "action" to "pause")
                    signOut()
                }
            }
        }, 8)
        settings.place(button(tr("Çıkış yap", "Sign out"), false) { signOut() }, 8)
    }
}

private fun MainActivity.changePassword() {
    screen("profile", { profile() })
    title(content, tr("Şifreyi değiştir", "Change password"))
    val current = field(content, tr("Geçerli şifre", "Current password"), type = PASSWORD)
    val replacement = field(content, tr("Yeni şifre", "New password"), type = PASSWORD)
    content.place(button(tr("Kaydet", "Save")) {
        task {
            val user = auth.currentUser ?: error("auth")
            if (replacement.text.length < 6) invalid("En az 6 karakter girin.", "Use at least 6 characters.")
            user.reauthenticate(EmailAuthProvider.getCredential(user.email.orEmpty(), current.text.toString())).await()
            user.updatePassword(replacement.text.toString()).await()
            info(tr("Şifre değiştirildi.", "Password changed."))
            profile()
        }
    }, 14)
}

private suspend fun MainActivity.resetPassword(email: String) {
    if (!android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
        invalid("Geçerli bir e-posta girin.", "Enter a valid email address.")
    }
    auth.setLanguageCode(tr("tr", "en"))
    auth.sendPasswordResetEmail(email).await()
    info(tr("Sıfırlama isteği alındı. E-postanızı kontrol edin.", "Reset requested. Check your inbox."))
}

private fun MainActivity.signOut() {
    auth.signOut()
    isAdmin = false
    cart.clear()
    checkoutId = null
    login()
}
