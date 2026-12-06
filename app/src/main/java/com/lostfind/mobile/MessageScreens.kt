package com.lostfind.mobile

import android.text.InputType
import android.view.View
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.Query
import kotlinx.coroutines.tasks.await

internal fun MainActivity.inbox() {
    screen("messages")
    val current = version
    title(content, tr("Mesajlar ve talepler", "Messages and claims"))
    val tabs = row()
    tabs.share(button(tr("Taleplerim", "My claims"), false) { claims(false) })
    tabs.share(button(tr("Gelen talepler", "Incoming claims"), false) { claims(true) }, 7)
    content.place(tabs, 12)
    val list = column()
    content.place(list)
    listener = db.collection("chats").whereArrayContains("members", uid)
        .addSnapshotListener { snapshot, error ->
            if (version != current) return@addSnapshotListener
            list.removeAllViews()
            if (error != null) {
                list.place(text(tr("Mesajlar yüklenemedi.", "Could not load messages."), 15f, muted), 10)
                return@addSnapshotListener
            }
            val chats = snapshot?.documents.orEmpty().sortedByDescending { it.getTimestamp("created")?.seconds }
            if (chats.isEmpty()) list.place(text(tr("Henüz görüşme yok.", "No conversations yet."), 15f, muted), 12)
            chats.forEach { thread ->
                val box = card(list)
                box.place(text(thread.string("title"), 19f, bold = true))
                if (thread.getBoolean("closed") == true) {
                    box.place(text(tr("Görüşme kapalı", "Conversation closed"), 14f, muted), 5)
                }
                box.place(button(tr("Görüşmeyi aç", "Open conversation"), false) { chat(thread.id) }, 9)
            }
        }
}

internal fun MainActivity.claimForm(id: String, title: String) {
    screen("messages", { postDetails(id) })
    title(content, tr("Sahiplik talebi", "Ownership claim"), title)
    val box = card()
    box.place(text(tr(
        "Fotoğrafta görünmeyen bir ayrıntıyı yaz. Bu yanıtı sadece sen ve ilan sahibi görebilir.",
        "Describe a detail that is not visible in the photo. Only you and the finder can see your answer."
    )))
    val proof = field(box, tr("Ayırt edici ayrıntı", "Identifying detail"), max = 600, lines = 4)
    box.place(button(tr("Özel talebi gönder", "Send private claim")) {
        task {
            if (proof.value().length < 5) {
                invalid("Eşyayı ayırt eden bir ayrıntı yazın.", "Describe a detail that identifies your item.")
            }
            call("claimItem", "post" to id, "proof" to proof.value())
            claims(false, id)
        }
    }, 12)
}

internal fun MainActivity.claims(incoming: Boolean, post: String? = null) {
    screen("messages", { if (post == null) inbox() else postDetails(post) })
    val current = version
    title(content, if (incoming) tr("Gelen talepler", "Incoming claims") else tr("Taleplerim", "My claims"))
    val list = column()
    content.place(list)
    listener = db.collection("claims").whereEqualTo(if (incoming) "finder" else "claimant", uid)
        .addSnapshotListener { snapshot, error ->
            if (version != current) return@addSnapshotListener
            list.removeAllViews()
            if (error != null) {
                list.place(text(tr("Talepler yüklenemedi.", "Could not load claims."), 15f, muted), 10)
                return@addSnapshotListener
            }
            val claims = snapshot?.documents.orEmpty().filter { post == null || it.string("post") == post }
                .sortedByDescending { it.getTimestamp("created")?.seconds }
            if (claims.isEmpty()) list.place(text(tr("Henüz talep yok.", "No claims yet."), 15f, muted), 12)
            claims.forEach { claim -> claimCard(list, claim, incoming, post) }
        }
}

private fun MainActivity.claimCard(
    list: android.widget.LinearLayout, claim: DocumentSnapshot, incoming: Boolean, post: String?
) {
    val status = claim.string("status")
    val box = card(list)
    box.place(text(claim.string("title"), 18f, bold = true))
    box.place(text(when (status) {
        "APPROVED" -> tr("Onaylandı", "Approved")
        "REJECTED" -> tr("Reddedildi", "Declined")
        "RETURNED" -> tr("Teslim edildi", "Returned")
        else -> tr("İnceleme bekliyor", "Awaiting review")
    }, 13f, green, true), 5)
    if (incoming) box.place(text(claim.string("claimantName"), 14f, muted), 5)
    box.place(text(claim.string("proof")), 9)
    if (incoming && status == "PENDING") {
        fun review(action: String) {
            task { call("reviewClaim", "id" to claim.id, "action" to action) }
        }
        val actions = row()
        actions.share(button(tr("Onayla", "Approve")) {
            confirm(tr("Tarif eşleşiyor mu?", "Does the description match?")) { review("approve") }
        })
        actions.share(button(tr("Reddet", "Decline"), false) {
            confirm(tr("Bu talep reddedilsin mi?", "Decline this claim?")) { review("reject") }
        }, 8)
        box.place(actions, 10)
    }
    if (status == "APPROVED") {
        box.place(button(tr("Görüşmeyi aç", "Open conversation")) { chat(claim.id) }, 10)
        if (incoming) {
            val code = field(box, tr("6 haneli teslim kodu", "6-digit handover code"), max = 6, type = InputType.TYPE_CLASS_NUMBER)
            box.place(button(tr("Teslimi doğrula", "Confirm handover"), false) {
                task {
                    if (code.value().length != 6) invalid("6 haneli kodu girin.", "Enter the 6-digit code.")
                    call("reviewClaim", "id" to claim.id, "action" to "finish", "code" to code.value())
                    claims(true, post)
                }
            }, 8)
            box.place(button(tr("Onayı iptal et", "Cancel approval"), false) {
                confirm(tr("Talep onayı iptal edilsin mi?", "Cancel this approval?")) {
                    task { call("reviewClaim", "id" to claim.id, "action" to "cancel"); claims(true, post) }
                }
            }, 8)
        } else {
            box.place(button(tr("Teslim kodunu göster", "Show handover code"), false) {
                task {
                    val code = db.collection("handoffCodes").document(claim.id).get().await().string("code")
                    if (code.isBlank()) invalid("Kod artık kullanılamaz.", "The code is no longer available.")
                    android.app.AlertDialog.Builder(this@claimCard)
                        .setTitle(code)
                        .setMessage(tr("Bu kodu yalnızca eşyayı teslim alırken göster.", "Show this code only when collecting the item."))
                        .setPositiveButton(tr("Kapat", "Close"), null).show()
                }
            }, 8)
        }
    }
}

internal fun MainActivity.chat(id: String) {
    screen("messages", { inbox() })
    val current = version
    load {
        val thread = db.collection("chats").document(id)
        val document = thread.get().await()
        if (version != current) return@load
        if (!document.exists()) {
            title(content, tr("Görüşme bulunamadı", "Conversation unavailable"))
            return@load
        }
        title(content, document.string("title"), tr("Özel görüşme", "Private conversation"))
        val list = column()
        content.place(list)
        if (document.getBoolean("closed") != true) {
            val input = field(content, tr("Mesaj", "Message"), max = 1500, lines = 2)
            content.place(button(tr("Gönder", "Send")) {
                task {
                    val value = input.value()
                    if (value.isEmpty()) invalid("Mesajınızı yazın.", "Write a message first.")
                    thread.collection("messages").add(mapOf(
                        "sender" to uid, "text" to value, "created" to FieldValue.serverTimestamp()
                    )).await()
                    input.text.clear()
                }
            }, 9)
        }
        listener = thread.collection("messages").orderBy("created", Query.Direction.DESCENDING).limit(100)
            .addSnapshotListener { snapshot, error ->
                if (version != current) return@addSnapshotListener
                list.removeAllViews()
                if (error != null) {
                    list.place(text(tr("Mesajlar yüklenemedi.", "Could not load messages."), 15f, muted), 10)
                    return@addSnapshotListener
                }
                val rows = snapshot?.documents.orEmpty().asReversed()
                if (rows.isEmpty()) list.place(text(tr("Henüz mesaj yok.", "No messages yet."), 15f, muted), 10)
                rows.forEach { message ->
                    val mine = message.string("sender") == uid
                    val bubble = if (mine) card(list, pale) else card(list)
                    bubble.place(text(if (mine) tr("Sen", "You") else tr("Diğer kullanıcı", "Other user"), 12f, green, true))
                    bubble.place(text(message.string("text")), 4)
                }
                if (rows.isNotEmpty()) scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
            }
    }
}
