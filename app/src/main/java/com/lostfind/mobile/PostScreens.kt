package com.lostfind.mobile

import android.graphics.Color
import android.text.Editable
import android.text.TextWatcher
import android.widget.LinearLayout
import android.view.Gravity
import android.view.View
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.Query
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

internal fun MainActivity.posts() {
    screen("posts")
    val current = version
    val hero = card(color = deep)
    hero.setPadding(dp(18), dp(18), dp(18), dp(18))
    hero.place(text(tr("Kayıp ve bulunan eşyalar", "Lost and found"), 29f, Color.WHITE, true))
    hero.place(text(tr("İlanları ara veya yeni bir ilan paylaş.", "Browse listings or add your own."), 15f, pale), 6)
    val newPost = button(tr("+ İlan ver", "+ New listing"), false) { postForm() }
    newPost.background = ripple(pale, 12)
    hero.place(newPost, 13)
    val search = field(content, tr("Eşya veya konum ara", "Search items or places"))
    val filters = row()
    content.place(filters, 10)
    val list = column()
    content.place(list, 5)
    var items: List<DocumentSnapshot> = emptyList()
    var loaded = false
    fun update() {
        list.removeAllViews()
        if (!loaded) {
            list.place(text(tr("İlanlar yükleniyor…", "Loading listings…"), 15f, muted), 12)
            return
        }
        val locale = if (english) Locale.ENGLISH else Locale.forLanguageTag("tr")
        val query = search.value().lowercase(locale)
        val results = items.filter {
            (postFilter == "ALL" || it.string("type") == postFilter) &&
                listOf("title", "description", "place").any { field -> it.string(field).lowercase(locale).contains(query) }
        }
        if (results.isEmpty()) list.place(text(tr("Bu aramada ilan bulunamadı.", "No listings found."), 15f, muted), 12)
        results.forEach { postCard(list, it) }
    }
    fun showFilters() {
        filters.removeAllViews()
        listOf("ALL" to tr("Tümü", "All"), "LOST" to tr("Kayıp", "Lost"), "FOUND" to tr("Bulunan", "Found"))
            .forEachIndexed { index, (key, label) ->
                filters.share(button(label, postFilter == key) { postFilter = key; showFilters(); update() },
                    if (index == 0) 0 else 6)
            }
    }
    search.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = update()
        override fun afterTextChanged(s: Editable?) = Unit
    })
    showFilters()
    update()
    listener = db.collection("posts").orderBy("created", Query.Direction.DESCENDING).limit(150)
        .addSnapshotListener { snapshot, error ->
            if (version != current) return@addSnapshotListener
            if (error != null) {
                list.removeAllViews()
                list.place(text(tr("İlanlar yüklenemedi.", "Could not load listings."), 15f, muted), 12)
                list.place(button(tr("Tekrar dene", "Retry"), false) { posts() }, 8)
                return@addSnapshotListener
            }
            items = snapshot?.documents.orEmpty()
            loaded = true
            update()
        }
}

private fun MainActivity.postCard(parent: LinearLayout, post: DocumentSnapshot) {
    val box = card(parent)
    box.background = ripple(Color.WHITE, 18, line)
    box.isFocusable = true
    box.contentDescription = listOf(postTag(post), post.string("title"), post.string("place")).joinToString(", ")
    box.setOnClickListener { postDetails(post.id) }
    val layout = row()
    box.place(layout)
    val photo = post.string("photo")
    if (photo.isNotEmpty()) layout.addView(image(photo, 79), LinearLayout.LayoutParams(dp(79), dp(79)))
    val labels = column()
    layout.share(labels, if (photo.isEmpty()) 0 else 12)
    val status = text(postTag(post), 12f,
        if (post.string("type") == "LOST") Color.rgb(128, 65, 33) else green, true)
    status.setPadding(dp(8), dp(4), dp(8), dp(4))
    status.background = bg(if (post.string("type") == "LOST") Color.rgb(250, 236, 224) else pale, 8)
    labels.addView(status, LinearLayout.LayoutParams(-2, -2))
    labels.place(text(post.string("title"), 19f, bold = true), 4)
    labels.place(text(post.string("place"), 13f, muted), 4)
    layout.addView(text("›", 24f, green).apply {
        gravity = Gravity.CENTER
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }, LinearLayout.LayoutParams(dp(24), dp(42)))
}

private fun MainActivity.postTag(post: DocumentSnapshot): String = when {
    post.string("status") == "RETURNED" -> tr("Teslim edildi", "Returned")
    post.string("type") == "LOST" -> tr("Kayıp eşya", "Lost item")
    else -> tr("Bulunan eşya", "Found item")
}

internal fun MainActivity.postForm(post: DocumentSnapshot? = null) {
    val previous: () -> Unit = if (post == null) ({ posts() }) else ({ postDetails(post.id) })
    screen("posts", previous)
    val current = version
    title(content, if (post == null) tr("Yeni ilan", "New listing") else tr("İlanı düzenle", "Edit listing"))
    val box = card()
    var type = post?.string("type") ?: "LOST"
    val privacy = text("", 14f, muted)
    if (post == null) {
        val types = row()
        box.place(types)
        fun showTypes() {
            types.removeAllViews()
            types.share(button(tr("Kaybettim", "I lost it"), type == "LOST") { type = "LOST"; showTypes() })
            types.share(button(tr("Buldum", "I found it"), type == "FOUND") { type = "FOUND"; showTypes() }, 8)
            privacy.text = if (type == "FOUND") tr(
                "Eşyayı ayırt eden bir ayrıntıyı fotoğrafta ve açıklamada gizli tut.",
                "Keep one identifying detail out of the photo and description."
            ) else tr("Eşyanın görüldüğü yaklaşık yeri seç.", "Choose the approximate place where you last saw it.")
        }
        showTypes()
        box.place(privacy, 10)
    }
    val title = field(box, tr("Eşya adı", "Item name"), post?.string("title").orEmpty(), 100)
    val description = field(box, tr("Açıklama", "Description"), post?.string("description").orEmpty(), 1400, lines = 3)
    var place = post?.let { Place(it.string("place"), it.getDouble("lat") ?: 0.0, it.getDouble("lon") ?: 0.0) }
    val selected = text(place?.label.orEmpty(), 14f, green, true)
    box.place(selected, 12)
    val search = field(box, tr("İl veya ilçe", "City or district"), max = 80)
    val results = column()
    box.place(button(tr("Konum ara", "Find location"), false) {
        task {
            if (search.value().length < 2) invalid("En az iki harf girin.", "Enter two or more letters.")
            results.removeAllViews()
            val matching = LocationServices.find(search.value(), tr("tr", "en"))
            if (version != current) return@task
            if (matching.isEmpty()) results.place(text(tr("Konum bulunamadı.", "No locations found."), 14f, muted), 6)
            matching.forEach { location ->
                results.place(button(location.label, false) {
                    place = location
                    selected.text = location.label
                    results.removeAllViews()
                }, 5)
            }
        }
    }, 6)
    box.place(results)
    val photos = photos(card(), post?.string("photo").orEmpty())
    content.place(button(tr("İlanı kaydet", "Save listing")) {
        task {
            val location = place ?: invalid("Aramadan bir konum seçin.", "Select a location from the results.")
            if (title.value().isEmpty() || description.value().isEmpty()) {
                invalid("Eşya adı ve açıklama gerekli.", "Item name and description are required.")
            }
            val fields = mapOf(
                "title" to title.value(), "description" to description.value(), "place" to location.label,
                "lat" to location.lat, "lon" to location.lon, "photo" to photos()
            )
            val collection = db.collection("posts")
            if (post == null) {
                val result = collection.add(fields + mapOf("owner" to uid, "type" to type, "status" to "OPEN",
                    "created" to FieldValue.serverTimestamp(), "claim" to "")).await()
                if (version == current) postDetails(result.id)
            } else {
                collection.document(post.id).update(fields).await()
                if (version == current) postDetails(post.id)
            }
        }
    }, 14)
}

internal fun MainActivity.postDetails(id: String) {
    screen("posts", { posts() })
    val current = version
    load {
        val document = db.collection("posts").document(id)
        val post = document.get().await()
        if (version != current) return@load
        if (!post.exists()) {
            title(content, tr("İlan bulunamadı", "Listing unavailable"))
            return@load
        }
        title(content, post.string("title"), postTag(post))
        val box = card()
        val photo = post.string("photo")
        if (photo.isNotBlank()) box.addView(image(photo, 210))
        box.place(text(post.string("place"), 15f, green, true), if (photo.isBlank()) 0 else 10)
        box.place(text(post.string("description")), 8)
        val open = post.string("status") == "OPEN"
        val found = post.string("type") == "FOUND"
        val owner = post.string("owner") == uid
        val reserved = post.string("claim").isNotEmpty()
        if (owner && open && !reserved) {
            box.place(button(tr("Düzenle", "Edit"), false) { postForm(post) }, 12)
            if (!found) box.place(button(tr("Teslim edildi", "Mark returned"), false) {
                confirm(tr("İlanı teslim edildi olarak kapat?", "Mark this listing as returned?")) {
                    task { document.update("status", "RETURNED").await(); postDetails(id) }
                }
            }, 8)
        }
        if ((owner && !reserved) || (isAdmin && !reserved)) box.place(button(tr("İlanı sil", "Delete listing"), false) {
            confirm(tr("Bu ilan silinsin mi?", "Delete this listing?")) {
                task { document.delete().await(); posts() }
            }
        }, 8)
        if (found) {
            if (owner) {
                box.place(button(tr("Gelen talepler", "Incoming claims")) { claims(true, id) }, 10)
            } else if (open && !reserved) {
                box.place(button(tr("Eşya benim", "Claim this item")) { claimForm(id, post.string("title")) }, 12)
            }
            if (!owner) box.place(button(tr("Taleplerim", "My claims"), false) { claims(false, id) }, 8)
        } else if (open && !owner) {
            box.place(button(tr("İlan sahibine yaz", "Message owner")) {
                task {
                    val result = call("openChat", "post" to id)
                    chat(checkNotNull(result["id"] as? String))
                }
            }, 12)
        }
        val lat = post.getDouble("lat") ?: return@load
        val lon = post.getDouble("lon") ?: return@load
        val weather = card(color = Color.rgb(236, 242, 245))
        weather.place(text(tr("Konumda hava tahmini", "Local weather forecast"), 16f, bold = true))
        val value = text(tr("Tahmin alınıyor…", "Loading forecast…"), 14f, muted)
        weather.place(value, 5)
        weather.place(text("MET Norway", 12f, muted), 4)
        try {
            val forecast = LocationServices.forecast(Place(post.string("place"), lat, lon))
            if (version == current) {
                val condition = when {
                    "rain" in forecast.code -> tr("Yağmur", "Rain")
                    "snow" in forecast.code -> tr("Kar", "Snow")
                    "cloud" in forecast.code -> tr("Bulutlu", "Cloudy")
                    "clear" in forecast.code || "fair" in forecast.code -> tr("Açık", "Clear")
                    else -> ""
                }
                value.text = listOf(String.format(Locale.getDefault(), "%.1f °C", forecast.temperature), condition)
                    .filter(String::isNotEmpty).joinToString(" · ")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (version == current) value.text = tr("Tahmin şu anda alınamadı.", "Weather is currently unavailable.")
        }
    }
}
