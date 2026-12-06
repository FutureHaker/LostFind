package com.lostfind.mobile

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.text.NumberFormat
import java.util.Locale

data class CartLine(val id: String, val name: String, val price: Long, val stock: Long, val quantity: Int = 1)

@Suppress("DEPRECATION")
class MainActivity : Activity() {
    internal val auth by lazy { FirebaseAuth.getInstance() }
    internal val db by lazy { FirebaseFirestore.getInstance() }
    internal val functions by lazy { FirebaseFunctions.getInstance() }
    internal val uid get() = auth.currentUser?.uid.orEmpty()
    internal var isAdmin = false
    internal var english = false
    internal val cart = linkedMapOf<String, CartLine>()
    internal var checkoutId: String? = null
    internal var postFilter = "ALL"
    internal var listener: ListenerRegistration? = null
    internal lateinit var content: LinearLayout
    internal lateinit var scroll: ScrollView
    internal var version = 0
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var busy = false
    private var photoResult: ((String) -> Unit)? = null
    private var back: (() -> Unit)? = null

    internal val ink = Color.rgb(21, 37, 31)
    internal val muted = Color.rgb(76, 94, 85)
    internal val green = Color.rgb(29, 89, 71)
    internal val paper = Color.rgb(245, 246, 241)
    internal val line = Color.rgb(215, 226, 216)
    internal val pale = Color.rgb(228, 238, 211)
    internal val deep = Color.rgb(21, 64, 51)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        english = getPreferences(MODE_PRIVATE).getBoolean("english", false)
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT
            ) { back?.invoke() ?: finish() }
        }
        if (uid.isEmpty()) login() else session()
    }

    override fun onDestroy() {
        listener?.remove()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBackPressed() {
        val action = back
        if (action == null) super.onBackPressed() else action()
    }

    internal fun tr(turkish: String, en: String) = if (english) en else turkish
    internal fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
    internal fun money(cents: Long): String =
        NumberFormat.getCurrencyInstance(Locale.forLanguageTag("tr-TR")).format(cents / 100.0)

    internal fun alternateLanguage(action: () -> Unit) {
        english = !english
        getPreferences(MODE_PRIVATE).edit().putBoolean("english", english).apply()
        action()
    }

    internal fun bg(color: Int, radius: Int = 14, stroke: Int? = null) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            stroke?.let { setStroke(dp(1), it) }
        }

    internal fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    internal fun row() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    internal fun text(value: String, size: Float = 16f, color: Int = ink, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setLineSpacing(dp(2).toFloat(), 1f)
        }

    internal fun title(parent: LinearLayout, value: String, intro: String? = null) {
        parent.place(text(value, 31f, bold = true))
        intro?.let { parent.place(text(it, 15f, muted), 4) }
    }

    internal fun card(parent: LinearLayout = content, color: Int = Color.WHITE): LinearLayout =
        column().apply {
            background = bg(color, 18, if (color == Color.WHITE) line else null)
            setPadding(dp(16), dp(15), dp(16), dp(15))
            parent.place(this, 12)
        }

    internal fun ripple(color: Int, radius: Int = 14, stroke: Int? = null) =
        RippleDrawable(ColorStateList.valueOf(0x242D6955), bg(color, radius, stroke), bg(Color.WHITE, radius))

    internal fun button(value: String, primary: Boolean = true, action: () -> Unit) =
        Button(this).apply {
            text = value
            textSize = 14f
            isAllCaps = false
            setTextColor(if (primary) Color.WHITE else green)
            minHeight = dp(46)
            minimumHeight = dp(46)
            setPadding(dp(12), dp(7), dp(12), dp(7))
            background = ripple(if (primary) green else Color.WHITE, 12, if (primary) null else line)
            setOnClickListener { action() }
        }

    private fun nav(value: String, icon: Int, active: Boolean, action: () -> Unit) =
        column().apply {
            gravity = Gravity.CENTER
            minimumHeight = dp(58)
            background = ripple(if (active) pale else Color.WHITE, 15)
            isFocusable = true
            isSelected = active
            contentDescription = value
            setOnClickListener { action() }
            addView(ImageView(this@MainActivity).apply {
                setImageResource(icon)
                imageTintList = ColorStateList.valueOf(if (active) green else muted)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(23), dp(23)))
            addView(text(value, 11f, if (active) green else muted, active).apply {
                gravity = Gravity.CENTER
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            })
        }

    internal fun field(
        parent: LinearLayout, label: String, value: String = "", max: Int = 120,
        type: Int = InputType.TYPE_CLASS_TEXT, lines: Int = 1
    ): EditText {
        val caption = text(label, 13f, muted, true)
        parent.place(caption, 12)
        val result = EditText(this).apply {
            id = View.generateViewId()
            setText(value)
            hint = label
            textSize = 16f
            setTextColor(ink)
            setHintTextColor(muted)
            minHeight = dp(49)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = bg(Color.WHITE, 11, line)
            setSingleLine(lines == 1)
            inputType = if (lines > 1) type or InputType.TYPE_TEXT_FLAG_MULTI_LINE else type
            minLines = lines
            filters = arrayOf(InputFilter.LengthFilter(max))
            gravity = Gravity.TOP or Gravity.START
        }
        caption.labelFor = result.id
        parent.place(result, 4)
        return result
    }

    internal fun screen(section: String = "", previous: (() -> Unit)? = null, tabs: Boolean = true) {
        version++
        listener?.remove()
        listener = null
        back = previous
        val root = column().apply { setBackgroundColor(paper) }
        val bar = row().apply { setPadding(dp(20), dp(9), dp(20), dp(8)) }
        if (previous != null) {
            bar.addView(button(tr("‹ Geri", "‹ Back"), false, previous))
        } else {
            val mark = ImageView(this).apply {
                setImageResource(R.drawable.ic_lostfind)
                background = bg(green, 9)
                clipToOutline = true
            }
            bar.addView(mark, LinearLayout.LayoutParams(dp(31), dp(31)).apply { marginEnd = dp(8) })
        }
        bar.share(text("LostFind", 22f, green, true), if (previous == null) 0 else 10)
        if (uid.isEmpty()) bar.addView(button(tr("EN", "TR"), false) { alternateLanguage { login() } })
        root.place(bar)
        scroll = ScrollView(this).apply { isFillViewport = true; clipToPadding = false }
        content = column().apply {
            setPadding(dp(20), dp(14), dp(20), dp(25))
            isFocusableInTouchMode = true
        }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        if (tabs && uid.isNotEmpty()) {
            val footer = row().apply {
                setBackgroundColor(Color.WHITE)
                setPadding(dp(7), dp(6), dp(7), dp(6))
            }
            footer.share(nav(tr("İlanlar", "Listings"), R.drawable.nav_search, section == "posts") { posts() })
            footer.share(nav(tr("Mesajlar", "Messages"), R.drawable.nav_chat, section == "messages") { inbox() }, 4)
            footer.share(nav(tr("Mağaza", "Shop"), R.drawable.nav_shop, section == "shop") { shop() }, 4)
            footer.share(nav(tr("Profil", "Profile"), R.drawable.nav_profile, section == "profile") { profile() }, 4)
            root.place(footer)
        }
        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener { view, insets ->
                val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                val ime = insets.getInsets(WindowInsets.Type.ime())
                view.setPadding(safe.left, safe.top, safe.right, maxOf(safe.bottom, ime.bottom))
                insets
            }
            window.setDecorFitsSystemWindows(false)
            val appearance = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(appearance, appearance)
        }
        setContentView(root)
        content.requestFocus()
    }

    internal fun info(value: String) = Toast.makeText(this, value, Toast.LENGTH_LONG).show()
    internal fun invalid(turkish: String, en: String): Nothing = throw IllegalArgumentException(tr(turkish, en))

    internal fun describe(error: Throwable): String {
        val message = error.message.orEmpty()
        return when {
            message == "stock" -> tr("Stok değişti. Sepeti kontrol edin.", "Stock changed. Check your basket.")
            message == "price-changed" -> tr("Ürünün fiyatı veya durumu değişti. Ürünü sepetten çıkarıp yeniden ekleyin.", "The price or availability changed. Remove the product and add it again.")
            message == "wrong-code" -> tr("Teslim kodu eşleşmedi.", "The handover code did not match.")
            message == "code-locked" -> tr("Kod kilitlendi. Onayı iptal edin.", "The code is locked. Cancel approval.")
            message == "claim-exists" -> tr("Bu ilan için talebiniz var.", "You already have a claim for this listing.")
            message == "claim-closed" || message == "invalid-status" ->
                tr("Durum değişti. Ekranı yenileyin.", "The status changed. Refresh the screen.")
            error is IllegalArgumentException -> message
            error is com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException ->
                tr("Güvenlik için çıkış yapıp tekrar giriş yapın.", "Sign out and sign in again for security.")
            error is com.google.firebase.auth.FirebaseAuthException ->
                tr("Hesap işlemi başarısız. Bilgilerinizi kontrol edin.", "Account operation failed. Check your details.")
            error is FirebaseFunctionsException && error.code == FirebaseFunctionsException.Code.PERMISSION_DENIED ->
                tr("Bu işleme yetkiniz yok.", "You do not have access to this action.")
            else -> tr("İşlem tamamlanamadı. Bağlantınızı kontrol edin.", "Could not complete the action. Check your connection.")
        }
    }

    internal fun task(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(content.windowToken, 0)
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                info(describe(e))
            } finally {
                busy = false
            }
        }
    }

    internal fun load(action: suspend () -> Unit) {
        val current = version
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (current == version) info(describe(e))
            }
        }
    }

    internal suspend fun call(name: String, vararg params: Pair<String, Any>): Map<*, *> =
        functions.getHttpsCallable(name).call(mapOf(*params)).await().data as? Map<*, *> ?: emptyMap<String, Any>()

    internal fun confirm(message: String, run: () -> Unit) {
        AlertDialog.Builder(this).setMessage(message)
            .setNegativeButton(tr("Vazgeç", "Cancel"), null)
            .setPositiveButton(tr("Onayla", "Confirm")) { _, _ -> run() }.show()
    }

    internal fun image(encoded: String, height: Int = 160): ImageView = ImageView(this).apply {
        layoutParams = LinearLayout.LayoutParams(-1, dp(height))
        background = bg(pale, 12)
        clipToOutline = true
        scaleType = ImageView.ScaleType.CENTER_CROP
        setImageBitmap(runCatching {
            Base64.decode(encoded, Base64.DEFAULT).let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        }.getOrNull())
    }

    internal fun photos(parent: LinearLayout, initial: String = ""): () -> String {
        var photo = initial
        val preview = image(initial)
        parent.addView(preview)
        preview.visibility = if (photo.isEmpty()) View.GONE else View.VISIBLE
        fun update(value: String) {
            photo = value
            preview.visibility = if (value.isEmpty()) View.GONE else View.VISIBLE
            preview.setImageDrawable(image(value).drawable)
        }
        val choices = row()
        choices.share(button(tr("Fotoğraf seç", "Choose photo"), false) {
            photoResult = ::update
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                type = "image/*"
                addCategory(Intent.CATEGORY_OPENABLE)
            }, 12)
        })
        choices.share(button(tr("Fotoğrafı kaldır", "Remove photo"), false) { update("") }, 8)
        parent.place(choices, 8)
        return { photo }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 12) return
        val accept = photoResult
        photoResult = null
        val uri = data?.data
        if (resultCode == RESULT_OK && uri != null && accept != null) {
            val current = version
            load {
                val photo = withContext(Dispatchers.IO) { encodePhoto(uri) }
                if (current == version) accept(photo)
            }
        }
    }

    private fun encodePhoto(uri: Uri): String {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        require(bounds.outWidth > 0 && bounds.outHeight > 0)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 850) sample *= 2
        val bitmap = contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: error("image")
        return try {
            val out = ByteArrayOutputStream()
            var quality = 85
            do {
                out.reset()
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
                quality -= 10
            } while (out.size() > 155000 && quality > 10)
            require(out.size() <= 155000)
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        } finally {
            bitmap.recycle()
        }
    }
}

internal fun EditText.value() = text.toString().trim()
internal fun com.google.firebase.firestore.DocumentSnapshot.string(key: String) = getString(key).orEmpty()

internal fun LinearLayout.place(view: View, top: Int = 0) {
    addView(view, LinearLayout.LayoutParams(-1, -2).apply {
        topMargin = (top * resources.displayMetrics.density + .5f).toInt()
    })
}

internal fun LinearLayout.share(view: View, space: Int = 0) {
    addView(view, LinearLayout.LayoutParams(0, -2, 1f).apply {
        marginStart = (space * resources.displayMetrics.density + .5f).toInt()
    })
}
