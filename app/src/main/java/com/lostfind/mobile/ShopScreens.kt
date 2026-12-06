package com.lostfind.mobile

import android.text.InputType
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import java.math.BigDecimal
import java.util.UUID
import kotlinx.coroutines.tasks.await

internal fun MainActivity.shop() {
    screen("shop")
    title(content, tr("Mağaza", "Shop"))
    val actions = row()
    actions.share(button(tr("Sepet", "Basket") + " (" + cart.values.sumOf { it.quantity } + ")") { basket() })
    actions.share(button(tr("Siparişlerim", "My orders"), false) { orderList(false) }, 8)
    content.place(actions, 12)
    val current = version
    val list = column()
    content.place(list)
    listener = db.collection("products").whereEqualTo("available", true)
        .addSnapshotListener { snapshot, error ->
            if (version != current) return@addSnapshotListener
            list.removeAllViews()
            if (error != null) {
                list.place(text(tr("Ürünler yüklenemedi.", "Could not load products."), 15f, muted), 10)
                return@addSnapshotListener
            }
            val products = snapshot?.documents.orEmpty().sortedBy { it.string("name") }
            if (products.isEmpty()) list.place(text(tr("Satışta ürün yok.", "No products for sale."), 15f, muted), 10)
            products.forEach { item ->
                val box = card(list)
                if (item.string("photo").isNotBlank()) box.addView(image(item.string("photo"), 130))
                box.place(text(item.string("name"), 20f, bold = true), 6)
                box.place(text(money(item.getLong("price") ?: 0), 16f, green, true), 4)
                box.place(button(tr("Ürünü aç", "View product"), false) { product(item.id) }, 9)
            }
        }
}

internal fun MainActivity.product(id: String) {
    screen("shop", { shop() })
    val current = version
    load {
        val item = db.collection("products").document(id).get().await()
        if (version != current) return@load
        if (!item.exists() || item.getBoolean("available") != true) {
            title(content, tr("Ürün satışta değil", "Product unavailable"))
            return@load
        }
        title(content, item.string("name"))
        val box = card()
        val photo = item.string("photo")
        if (photo.isNotBlank()) box.addView(image(photo, 200))
        val stock = item.getLong("stock") ?: 0
        val price = item.getLong("price") ?: 0
        box.place(text(money(price), 27f, green, true), 8)
        box.place(text(tr("Stokta $stock adet", "$stock in stock"), 14f, muted), 4)
        box.place(text(item.string("description")), 8)
        box.place(button(tr("Sepete ekle", "Add to basket")) {
            val quantity = (cart[id]?.quantity ?: 0) + 1
            if (quantity > stock || quantity > 100) {
                info(tr("Yeterli stok yok.", "Not enough stock."))
            } else if (cart.size >= 30 && id !in cart) {
                info(tr("Sepet en fazla 30 farklı ürün alır.", "The basket holds up to 30 different products."))
            } else {
                cart[id] = CartLine(id, item.string("name"), price, stock, quantity)
                checkoutId = null
                info(tr("Sepete eklendi.", "Added to basket."))
            }
        }, 12)
        box.place(button(tr("Sepeti aç", "Open basket"), false) { basket() }, 8)
    }
}

internal fun MainActivity.basket() {
    screen("shop", { shop() })
    title(content, tr("Sepet", "Basket"))
    if (cart.isEmpty()) {
        content.place(text(tr("Sepetin boş.", "Your basket is empty."), 16f, muted), 12)
        return
    }
    cart.values.forEach { item ->
        val box = card()
        box.place(text(item.name, 18f, bold = true))
        box.place(text(money(item.price * item.quantity), 16f, green, true), 5)
        val controls = row()
        controls.share(button("−", false) { updateCart(item, item.quantity - 1) })
        controls.share(text(item.quantity.toString(), 16f, bold = true).apply { gravity = android.view.Gravity.CENTER }, 5)
        controls.share(button("+", false) {
            if (item.quantity < item.stock && item.quantity < 100) updateCart(item, item.quantity + 1)
            else info(tr("Stok sınırına ulaştınız.", "Stock limit reached."))
        }, 5)
        box.place(controls, 10)
        box.place(button(tr("Sepetten çıkar", "Remove from basket"), false) { updateCart(item, 0) }, 7)
    }
    val total = cart.values.sumOf { it.price * it.quantity }
    val summary = card(color = pale)
    summary.place(text(tr("Toplam", "Total"), 14f, green, true))
    summary.place(text(money(total), 27f, bold = true), 5)
    summary.place(button(tr("Sipariş ver", "Place order")) {
        confirm(tr("Siparişi yönetici onayına gönder?", "Send the order for administrator approval?")) {
            task {
                val token = checkoutId ?: UUID.randomUUID().toString().also { checkoutId = it }
                call("checkout", "requestId" to token,
                    "items" to cart.values.map {
                        mapOf("id" to it.id, "quantity" to it.quantity, "expectedPrice" to it.price)
                    })
                cart.clear()
                checkoutId = null
                orderList(false)
            }
        }
    }, 12)
}

private fun MainActivity.updateCart(item: CartLine, quantity: Int) {
    if (quantity == 0) cart.remove(item.id) else cart[item.id] = item.copy(quantity = quantity)
    checkoutId = null
    basket()
}

internal fun MainActivity.orderList(manage: Boolean) {
    screen(if (manage) "profile" else "shop", { if (manage) admin() else shop() })
    title(content, if (manage) tr("Tüm siparişler", "All orders") else tr("Siparişlerim", "My orders"))
    val current = version
    val orders = db.collection("orders")
    val query = if (manage) orders else orders.whereEqualTo("buyer", uid)
    val list = column()
    content.place(list)
    listener = query.addSnapshotListener { snapshot, error ->
        if (version != current) return@addSnapshotListener
        list.removeAllViews()
        if (error != null) {
            list.place(text(tr("Siparişler yüklenemedi.", "Could not load orders."), 15f, muted), 10)
            return@addSnapshotListener
        }
        val data = snapshot?.documents.orEmpty().sortedByDescending { it.getTimestamp("created")?.seconds }
        if (data.isEmpty()) list.place(text(tr("Henüz sipariş yok.", "No orders yet."), 15f, muted), 10)
        data.forEach { order ->
            val accepted = order.string("status") == "APPROVED"
            val box = card(list)
            box.place(text(if (accepted) tr("Onaylandı", "Approved") else tr("Onay bekliyor", "Pending approval"),
                13f, green, true))
            if (manage) box.place(text(order.string("buyerName"), 17f, bold = true), 5)
            (order.get("lines") as? List<*>)?.filterIsInstance<Map<*, *>>()?.forEach { line ->
                box.place(text("${line["quantity"]} × ${line["name"]}"), 5)
            }
            box.place(text(money(order.getLong("total") ?: 0), 19f, bold = true), 8)
            if (manage && !accepted) box.place(button(tr("Siparişi onayla", "Approve order")) {
                confirm(tr("Sipariş onaylansın mı?", "Approve this order?")) {
                    task { orders.document(order.id).update(mapOf(
                        "status" to "APPROVED", "approved" to FieldValue.serverTimestamp()
                    )).await() }
                }
            }, 8)
        }
    }
}

internal fun MainActivity.admin() {
    screen("profile", { profile() })
    title(content, tr("Yönetim paneli", "Admin panel"))
    if (!isAdmin) return
    val box = card()
    box.place(button(tr("Ürünleri yönet", "Manage products")) { adminProducts() })
    box.place(button(tr("Kullanıcıları yönet", "Manage users")) { adminUsers() }, 9)
    box.place(button(tr("Siparişleri yönet", "Manage orders")) { orderList(true) }, 9)
}

private fun MainActivity.adminProducts() {
    screen("profile", { admin() })
    title(content, tr("Ürün yönetimi", "Product management"))
    content.place(button(tr("+ Ürün ekle", "+ Add product")) { productForm(null) }, 10)
    val current = version
    val list = column()
    content.place(list)
    listener = db.collection("products").orderBy("name").addSnapshotListener { snapshot, error ->
        if (version != current) return@addSnapshotListener
        list.removeAllViews()
        if (error != null) {
            list.place(text(tr("Ürünler yüklenemedi.", "Could not load products."), 15f, muted), 10)
            return@addSnapshotListener
        }
        snapshot?.documents.orEmpty().forEach { item ->
            val box = card(list)
            box.place(text(item.string("name"), 19f, bold = true))
            val available = item.getBoolean("available") == true
            val label = if (available) tr("Satışta", "On sale") else tr("Satış kapalı", "Off sale")
            box.place(text(label + " · " + (item.getLong("stock") ?: 0) + " · " +
                money(item.getLong("price") ?: 0), 14f, muted), 4)
            box.place(button(tr("Düzenle", "Edit"), false) { productForm(item) }, 9)
            box.place(button(tr("Sil", "Delete"), false) {
                confirm(tr("Ürün silinsin mi?", "Delete this product?")) {
                    task { item.reference.delete().await() }
                }
            }, 7)
        }
    }
}

private fun MainActivity.productForm(item: DocumentSnapshot?) {
    screen("profile", { adminProducts() })
    title(content, if (item == null) tr("Ürün ekle", "Add product") else tr("Ürünü düzenle", "Edit product"))
    val box = card()
    val name = field(box, tr("Ürün adı", "Product name"), item?.string("name").orEmpty(), 100)
    val description = field(box, tr("Açıklama", "Description"), item?.string("description").orEmpty(), 1400, lines = 3)
    val stock = field(box, tr("Stok adedi", "Stock quantity"), item?.getLong("stock")?.toString().orEmpty(),
        5, InputType.TYPE_CLASS_NUMBER)
    val currentPrice = item?.getLong("price")?.let { BigDecimal.valueOf(it, 2).toPlainString() }.orEmpty()
    val price = field(box, tr("Fiyat · TL", "Price · TRY"), currentPrice, 12,
        InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
    val available = android.widget.Switch(this).apply {
        text = tr("Satışa sun", "Available for sale")
        isChecked = item?.getBoolean("available") ?: true
    }
    box.place(available, 12)
    val photo = photos(card(), item?.string("photo").orEmpty())
    content.place(button(tr("Ürünü kaydet", "Save product")) {
        task {
            val count = stock.value().toLongOrNull()
            val cents = runCatching { BigDecimal(price.value().replace(',', '.')).movePointRight(2).longValueExact() }.getOrNull()
            if (name.value().isEmpty() || description.value().isEmpty() || count == null ||
                count !in 0L..10000 || cents == null || cents !in 1L..100000000) {
                invalid("Adı, açıklamayı, geçerli stok ve fiyatı girin.", "Enter a name, description, valid stock and price.")
            }
            if (available.isChecked && count == 0L) invalid("Satış için stok gerekli.", "Stock is required to list a product for sale.")
            val data = mapOf("name" to name.value(), "description" to description.value(), "stock" to count,
                "price" to cents, "photo" to photo(), "available" to available.isChecked)
            if (item == null) db.collection("products").add(data).await()
            else db.runTransaction { transaction ->
                if (transaction.get(item.reference).data != item.data) {
                    invalid("Ürün değişti. Yönetim ekranını yeniden açın.", "The product changed. Reopen the management screen.")
                }
                transaction.set(item.reference, data)
                Unit
            }.await()
            adminProducts()
        }
    }, 12)
}

private fun MainActivity.adminUsers() {
    screen("profile", { admin() })
    title(content, tr("Kullanıcı yönetimi", "User management"))
    val current = version
    val list = column()
    content.place(list)
    listener = db.collection("users").orderBy("name").addSnapshotListener { snapshot, error ->
        if (version != current) return@addSnapshotListener
        list.removeAllViews()
        if (error != null) {
            list.place(text(tr("Kullanıcılar yüklenemedi.", "Could not load users."), 15f, muted), 10)
            return@addSnapshotListener
        }
        snapshot?.documents.orEmpty().forEach { account ->
            val box = card(list)
            box.place(text(account.string("name"), 19f, bold = true))
            box.place(text(account.string("email"), 14f, muted), 4)
            val status = account.string("status")
            val label = when (status) {
                "ACTIVE" -> tr("Etkin", "Active")
                "PAUSED" -> tr("Pasif", "Paused")
                "FROZEN" -> tr("Donduruldu", "Frozen")
                else -> tr("Siliniyor", "Deleting")
            }
            box.place(text(label, 13f, green), 4)
            if (account.string("role") != "ADMIN") {
                if (status != "DELETING") {
                    box.place(button(tr("Bilgileri düzenle", "Edit details"), false) { editUser(account) }, 10)
                    val frozen = status == "FROZEN"
                    box.place(button(if (frozen) tr("Dondurmayı kaldır", "Unfreeze")
                        else tr("Hesabı dondur", "Freeze account"), false) {
                        task { call("changeStatus", "target" to account.id,
                            "action" to if (frozen) "unfreeze" else "freeze") }
                    }, 7)
                }
                box.place(button(tr("Hesabı sil", "Delete account"), false) {
                    confirm(tr("Bu kullanıcı hesabı kalıcı olarak silinsin mi?", "Permanently delete this user account?")) {
                        task { call("manageUser", "target" to account.id, "action" to "delete") }
                    }
                }, 7)
            }
        }
    }
}

private fun MainActivity.editUser(account: DocumentSnapshot) {
    screen("profile", { adminUsers() })
    title(content, tr("Kullanıcı bilgileri", "User details"))
    val name = field(content, tr("Ad ve soyad", "Full name"), account.string("name"), 100)
    val email = field(content, tr("E-posta", "Email"), account.string("email"), 160,
        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
    content.place(button(tr("Kaydet", "Save")) {
        task {
            call("manageUser", "action" to "edit", "target" to account.id, "name" to name.value(), "email" to email.value())
            adminUsers()
        }
    }, 12)
}
