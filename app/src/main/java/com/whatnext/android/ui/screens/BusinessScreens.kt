package com.whatnext.android.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.whatnext.android.model.*
import com.whatnext.android.ui.components.*
import com.whatnext.android.ui.theme.LocalWhatNextColors
import com.whatnext.android.ui.theme.WhatNextColors
import com.whatnext.android.util.FormatUtils

enum class BusinessPage {
    TOOLS, PROFILE, HOURS, CATALOG, PRODUCT_DETAIL, CATALOG_ITEM_EDITOR,
    CART, ORDERS, ORDER_DETAIL, AWAY_MESSAGE, GREETING_MESSAGE,
    QUICK_REPLIES, QUICK_REPLY_EDITOR, LABELS, LABEL_EDITOR, LISTS_CREATE, PAYMENTS
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BusinessScreens(
    state: AppState,
    initialPage: BusinessPage = BusinessPage.TOOLS,
    businessJid: String = state.businessCatalogs.keys.firstOrNull() ?: "6289876543210@s.whatsapp.net",
    onBack: () -> Unit,
    onOpenChat: (String) -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onUpdateOwnBusinessProfile: (BusinessProfile) -> Unit,
    onAddToCart: (String, BusinessProduct) -> Unit,
    onSetCartQuantity: (String, String, Int) -> Unit,
    onSubmitCartOrder: (String) -> Unit,
    onSaveLabel: (String, Int, String?) -> Unit,
    onDeleteLabel: (String) -> Unit,
    onCreateCustomList: (String, Int, Set<String>) -> Unit,
    onSaveQuickReply: (String, String, String?) -> Unit,
    onDeleteQuickReply: (String) -> Unit,
    onFilterChatsByLabel: (String) -> Unit,
    onShowToast: (String) -> Unit,
) {
    val colors = LocalWhatNextColors.current
    var page by remember { mutableStateOf(initialPage) }
    var activeBizJid by remember { mutableStateOf(businessJid) }
    var selectedProduct by remember { mutableStateOf<BusinessProduct?>(null) }
    var selectedOrder by remember { mutableStateOf<OrderDetails?>(null) }
    var editingLabel by remember { mutableStateOf<ChatLabel?>(null) }
    var editingQr by remember { mutableStateOf<QuickReply?>(null) }
    var hoursDraft by remember(state.ownBusinessProfile) {
        mutableStateOf(
            state.ownBusinessProfile?.hours?.ifEmpty { defaultWeekHours() } ?: defaultWeekHours(),
        )
    }

    val title = when (page) {
        BusinessPage.TOOLS -> "Business tools"
        BusinessPage.PROFILE -> "Business profile"
        BusinessPage.HOURS -> "Opening hours"
        BusinessPage.CATALOG -> "Catalog"
        BusinessPage.PRODUCT_DETAIL -> selectedProduct?.name ?: "Product"
        BusinessPage.CATALOG_ITEM_EDITOR -> "Add catalog item"
        BusinessPage.CART -> "Cart"
        BusinessPage.ORDERS -> "Orders"
        BusinessPage.ORDER_DETAIL -> selectedOrder?.let { "Order #${it.orderId}" } ?: "Order details"
        BusinessPage.AWAY_MESSAGE -> "Away message"
        BusinessPage.GREETING_MESSAGE -> "Greeting message"
        BusinessPage.QUICK_REPLIES -> "Quick replies"
        BusinessPage.QUICK_REPLY_EDITOR -> if (editingQr != null) "Edit quick reply" else "New quick reply"
        BusinessPage.LABELS -> "Labels"
        BusinessPage.LABEL_EDITOR -> if (editingLabel != null) "Edit label" else "New label"
        BusinessPage.LISTS_CREATE -> "Create custom list"
        BusinessPage.PAYMENTS -> "Payments"
    }

    fun stepBack() {
        page = when (page) {
            BusinessPage.TOOLS -> { onBack(); return }
            BusinessPage.HOURS -> BusinessPage.PROFILE
            BusinessPage.PRODUCT_DETAIL -> BusinessPage.CATALOG
            BusinessPage.CATALOG_ITEM_EDITOR -> BusinessPage.CATALOG
            BusinessPage.ORDER_DETAIL -> BusinessPage.ORDERS
            BusinessPage.QUICK_REPLY_EDITOR -> BusinessPage.QUICK_REPLIES
            BusinessPage.LABEL_EDITOR -> BusinessPage.LABELS
            BusinessPage.PAYMENTS, BusinessPage.LISTS_CREATE -> {
                if (initialPage == page) { onBack(); return } else BusinessPage.TOOLS
            }
            else -> {
                if (initialPage == page) { onBack(); return } else BusinessPage.TOOLS
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(colors.bgPanel)) {
        Row(
            modifier = Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = ::stepBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = colors.textPrimary)
            }
            Text(title, color = colors.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (page == BusinessPage.CATALOG || page == BusinessPage.PRODUCT_DETAIL) {
                Box(modifier = Modifier.clickable { page = BusinessPage.CART }.padding(12.dp)) {
                    Icon(Icons.Filled.ShoppingCart, contentDescription = "Cart", tint = colors.textPrimary)
                    if (state.totalCartCount > 0) {
                        Box(
                            modifier = Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-4).dp).size(17.dp).clip(CircleShape).background(colors.accent),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(state.totalCartCount.toString(), color = colors.onAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = colors.border)

        when (page) {
            BusinessPage.TOOLS -> {
                LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
                    item { SectionLabel("Business Profile & Storefront") }
                    item {
                        BizRow(Icons.Filled.Storefront, "Business profile", state.ownBusinessProfile?.description?.ifBlank { "Manage address, hours & website" } ?: "Set up your business profile") { page = BusinessPage.PROFILE }
                        BizRow(Icons.Filled.Inventory2, "Catalog", "${state.businessCatalogs[activeBizJid].orEmpty().count { !it.hidden }} active item(s)") { page = BusinessPage.CATALOG }
                        BizRow(Icons.Filled.ShoppingCart, "Cart", "${state.totalCartCount} item(s)") { page = BusinessPage.CART }
                        BizRow(Icons.Filled.ReceiptLong, "Orders", "${state.orders.size} order(s)") { page = BusinessPage.ORDERS }
                    }
                    item {
                        HorizontalDivider(color = colors.border, modifier = Modifier.padding(vertical = 6.dp))
                        SectionLabel("Messaging")
                    }
                    item {
                        BizRow(Icons.Filled.ScheduleSend, "Away message", if (state.settings.awayMessage.enabled) "On • ${state.settings.awayMessage.schedule}" else "Off") { page = BusinessPage.AWAY_MESSAGE }
                        BizRow(Icons.Filled.WavingHand, "Greeting message", if (state.settings.greetingMessage.enabled) "On • ${state.settings.greetingMessage.recipients}" else "Off") { page = BusinessPage.GREETING_MESSAGE }
                        BizRow(Icons.Filled.Bolt, "Quick replies", "${state.quickReplies.size} shortcuts") { page = BusinessPage.QUICK_REPLIES }
                    }
                    item {
                        HorizontalDivider(color = colors.border, modifier = Modifier.padding(vertical = 6.dp))
                        SectionLabel("Organization & Payments")
                    }
                    item {
                        BizRow(Icons.Filled.Label, "Labels", "${state.labels.size} labels") { page = BusinessPage.LABELS }
                        BizRow(Icons.Filled.PlaylistAdd, "Create custom list", "Group people and chats") { page = BusinessPage.LISTS_CREATE }
                        BizRow(Icons.Filled.Payments, "Payments", "Unavailable on linked devices") { page = BusinessPage.PAYMENTS }
                    }
                }
            }

            BusinessPage.PROFILE -> {
                val base = state.ownBusinessProfile ?: BusinessProfile()
                var desc by remember(base) { mutableStateOf(base.description) }
                var address by remember(base) { mutableStateOf(base.address.orEmpty()) }
                var email by remember(base) { mutableStateOf(base.email.orEmpty()) }
                var web1 by remember(base) { mutableStateOf(base.websites.getOrNull(0).orEmpty()) }
                var web2 by remember(base) { mutableStateOf(base.websites.getOrNull(1).orEmpty()) }
                var chosenCats by remember(base) { mutableStateOf(base.categories.map { it.id }.toSet()) }

                LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        Text("Business name", color = colors.textSecondary, fontSize = 12.sp)
                        Text(state.ownProfile.name, color = colors.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        Text("Business display name is managed on your primary phone.", color = colors.textFaint, fontSize = 11.5.sp)
                    }
                    item { OutlinedTextField(desc, { desc = it }, label = { Text("Description") }, modifier = Modifier.fillMaxWidth()) }
                    item { OutlinedTextField(address, { address = it }, label = { Text("Business address") }, modifier = Modifier.fillMaxWidth()) }
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.bgTile).clickable { page = BusinessPage.HOURS }.padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column {
                                Text("Opening hours", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                Text("${hoursDraft.count { it.mode != "closed" }} days open • Edit schedule", color = colors.textSecondary, fontSize = 12.5.sp)
                            }
                            Icon(Icons.Filled.ChevronRight, null, tint = colors.textSecondary)
                        }
                    }
                    item {
                        Text("Categories (max 3)", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            state.businessCategories.forEach { cat ->
                                val sel = cat.id in chosenCats
                                WhatNextChip(
                                    label = cat.name,
                                    selected = sel,
                                    onClick = {
                                        chosenCats = if (sel) chosenCats - cat.id
                                        else if (chosenCats.size < 3) chosenCats + cat.id
                                        else { onShowToast("Select up to 3 categories"); chosenCats }
                                    },
                                )
                            }
                        }
                    }
                    item { OutlinedTextField(web1, { web1 = it }, label = { Text("Website 1") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
                    item { OutlinedTextField(web2, { web2 = it }, label = { Text("Website 2 (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
                    item { OutlinedTextField(email, { email = it }, label = { Text("Email") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
                    item {
                        Button(
                            onClick = {
                                onUpdateOwnBusinessProfile(
                                    BusinessProfile(
                                        description = desc.trim(),
                                        email = email.trim().ifBlank { null },
                                        websites = listOf(web1.trim(), web2.trim()).filter { it.isNotEmpty() },
                                        categories = state.businessCategories.filter { it.id in chosenCats },
                                        address = address.trim().ifBlank { null },
                                        hoursTimezone = base.hoursTimezone ?: "UTC",
                                        hours = hoursDraft,
                                    ),
                                )
                                page = BusinessPage.TOOLS
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                            shape = RoundedCornerShape(22.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                        ) { Text("Save business profile", fontWeight = FontWeight.SemiBold) }
                    }
                }
            }

            BusinessPage.HOURS -> {
                val modes = listOf("specific_hours" to "08:00–20:00", "open_24h" to "Open 24 hours", "appointment_only" to "By appointment", "closed" to "Closed")
                LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(hoursDraft) { idx, h ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.bgTile).padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column {
                                Text(h.day.replaceFirstChar { it.uppercase() }, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                val label = when (h.mode) {
                                    "open_24h" -> "Open 24 hours"
                                    "appointment_only" -> "By appointment only"
                                    "closed" -> "Closed"
                                    else -> "${formatMinutes(h.openMinutes ?: 480)} – ${formatMinutes(h.closeMinutes ?: 1200)}"
                                }
                                Text(label, color = if (h.mode == "closed") colors.textFaint else colors.accent, fontSize = 13.sp)
                            }
                            TextButton(onClick = {
                                val curIdx = modes.indexOfFirst { it.first == h.mode }.coerceAtLeast(0)
                                val nextMode = modes[(curIdx + 1) % modes.size].first
                                hoursDraft = hoursDraft.toMutableList().also {
                                    it[idx] = h.copy(mode = nextMode, openMinutes = 480, closeMinutes = 1200)
                                }
                            }) { Text("Cycle", color = colors.accent) }
                        }
                    }
                    item {
                        Button(
                            onClick = { onShowToast("Hours updated"); page = BusinessPage.PROFILE },
                            colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                            shape = RoundedCornerShape(22.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                        ) { Text("Save hours") }
                    }
                }
            }

            BusinessPage.CATALOG -> {
                var q by remember { mutableStateOf("") }
                val products = state.businessCatalogs[activeBizJid].orEmpty().filter { !it.hidden && (q.isBlank() || it.name.contains(q, true)) }
                val collections = state.businessCollections[activeBizJid].orEmpty()
                Box(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        item {
                            OutlinedTextField(q, { q = it }, placeholder = { Text("Search catalog…") }, leadingIcon = { Icon(Icons.Filled.Search, null) }, singleLine = true, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth())
                        }
                        if (collections.isNotEmpty() && q.isBlank()) {
                            collections.forEach { col ->
                                item { SectionLabel(col.name) }
                                items(col.products.filter { !it.hidden }, key = { "${col.id}:${it.id}" }) { p ->
                                    ProductCardRow(p) { selectedProduct = p; page = BusinessPage.PRODUCT_DETAIL }
                                }
                            }
                            item { SectionLabel("All items") }
                        }
                        if (products.isEmpty()) {
                            item { EmptyPlaceholder(Icons.Filled.Inventory2, "No products found") }
                        } else {
                            items(products, key = { it.id }) { p ->
                                ProductCardRow(p) { selectedProduct = p; page = BusinessPage.PRODUCT_DETAIL }
                            }
                        }
                        item { Spacer(Modifier.height(72.dp)) }
                    }
                    FloatingActionButton(
                        onClick = { page = BusinessPage.CATALOG_ITEM_EDITOR },
                        containerColor = colors.accent,
                        contentColor = colors.onAccent,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                    ) { Icon(Icons.Filled.Add, contentDescription = "Add item") }
                }
            }

            BusinessPage.PRODUCT_DETAIL -> {
                val p = selectedProduct
                if (p == null) {
                    EmptyPlaceholder(Icons.Filled.ShoppingBag, "Product not selected")
                } else {
                    val bmp = rememberAssetBitmap(p.assetName)
                    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        item {
                            Box(Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(16.dp)).background(colors.bgTile), contentAlignment = Alignment.Center) {
                                if (bmp != null) Image(bmp.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                else Icon(Icons.Filled.ShoppingBag, null, tint = colors.accent, modifier = Modifier.size(72.dp))
                            }
                        }
                        item {
                            Text(p.name, color = colors.textPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                val price = p.saleAmount1000 ?: p.priceAmount1000
                                if (price != null) Text(FormatUtils.formatMoney(price, p.currency), color = colors.accent, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                if (p.saleAmount1000 != null && p.priceAmount1000 != null) {
                                    Text(FormatUtils.formatMoney(p.priceAmount1000, p.currency), color = colors.textFaint, fontSize = 15.sp, textDecoration = TextDecoration.LineThrough)
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(if (p.availability == "OUT_OF_STOCK") "Out of stock" else "In stock", color = if (p.availability == "OUT_OF_STOCK") colors.danger else colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(10.dp))
                            Text(p.description, color = colors.textSecondary, fontSize = 15.sp, lineHeight = 22.sp)
                        }
                        item {
                            Button(
                                onClick = { onAddToCart(activeBizJid, p) },
                                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                                shape = RoundedCornerShape(24.dp),
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                            ) { Icon(Icons.Filled.AddShoppingCart, null); Spacer(Modifier.width(8.dp)); Text("Add to cart", fontWeight = FontWeight.SemiBold) }
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = { onOpenChat(activeBizJid) },
                                shape = RoundedCornerShape(24.dp),
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                            ) { Icon(Icons.Filled.Chat, null); Spacer(Modifier.width(8.dp)); Text("Message business") }
                        }
                    }
                }
            }

            BusinessPage.CATALOG_ITEM_EDITOR -> {
                Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(colors.warning.copy(alpha = 0.16f)).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.Info, null, tint = colors.warning, modifier = Modifier.size(18.dp))
                        Text("Catalog item creation and edits sync from your primary phone. Companion devices cannot publish catalog items directly.", color = colors.textPrimary, fontSize = 12.5.sp)
                    }
                    OutlinedTextField("", {}, enabled = false, label = { Text("Item name") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField("", {}, enabled = false, label = { Text("Price") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField("", {}, enabled = false, label = { Text("Description") }, modifier = Modifier.fillMaxWidth())
                    Button(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth()) { Text("Save (phone-managed)") }
                }
            }

            BusinessPage.CART -> {
                val items = state.cart
                val total = items.sumOf { (it.product.saleAmount1000 ?: it.product.priceAmount1000 ?: 0L) * it.quantity }
                val currency = items.firstOrNull()?.product?.currency ?: "USD"
                if (items.isEmpty()) {
                    EmptyPlaceholder(Icons.Filled.ShoppingCart, "Your cart is empty", "Browse a business catalog to add items.")
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        LazyColumn(modifier = Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(items, key = { "${it.businessJid}:${it.product.id}" }) { ci ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.bgTile).padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(ci.product.name, color = colors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                        Text(FormatUtils.formatMoney(ci.product.saleAmount1000 ?: ci.product.priceAmount1000, ci.product.currency), color = colors.accent, fontSize = 13.sp)
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(onClick = { onSetCartQuantity(ci.businessJid, ci.product.id, ci.quantity - 1) }) { Icon(Icons.Filled.RemoveCircleOutline, null, tint = colors.textPrimary) }
                                        Text(ci.quantity.toString(), color = colors.textPrimary, fontWeight = FontWeight.Bold)
                                        IconButton(onClick = { onSetCartQuantity(ci.businessJid, ci.product.id, ci.quantity + 1) }) { Icon(Icons.Filled.AddCircleOutline, null, tint = colors.accent) }
                                    }
                                }
                            }
                        }
                        Column(modifier = Modifier.fillMaxWidth().background(colors.bgPanelAlt).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Estimated total", color = colors.textSecondary, fontSize = 15.sp)
                                Text(FormatUtils.formatMoney(total, currency), color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            }
                            Button(
                                onClick = { onSubmitCartOrder(items.first().businessJid); page = BusinessPage.ORDERS },
                                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                                shape = RoundedCornerShape(24.dp),
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                            ) { Text("Send order to business", fontWeight = FontWeight.SemiBold) }
                        }
                    }
                }
            }

            BusinessPage.ORDERS -> {
                if (state.orders.isEmpty()) EmptyPlaceholder(Icons.Filled.ReceiptLong, "No orders yet")
                else LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(state.orders, key = { it.orderId }) { ord ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.bgTile).clickable { selectedOrder = ord; page = BusinessPage.ORDER_DETAIL }.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column {
                                Text("Order #${ord.orderId}", color = colors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                Text("${ord.items.sumOf { it.quantity }} item(s)", color = colors.textSecondary, fontSize = 13.sp)
                            }
                            Text(FormatUtils.formatMoney(ord.total1000, ord.currency), color = colors.accent, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            BusinessPage.ORDER_DETAIL -> {
                val ord = selectedOrder
                if (ord == null) EmptyPlaceholder(Icons.Filled.ReceiptLong, "Order not found")
                else Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ord.items.forEach { item ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) {
                                Text("${item.quantity}× ${item.name}", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                if (item.variant.isNotBlank()) Text(item.variant, color = colors.textSecondary, fontSize = 12.sp)
                            }
                            Text(FormatUtils.formatMoney(item.priceAmount1000 * item.quantity, item.currency), color = colors.textPrimary, fontSize = 14.sp)
                        }
                    }
                    HorizontalDivider(color = colors.border)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Subtotal", color = colors.textSecondary)
                        Text(FormatUtils.formatMoney(ord.subtotal1000, ord.currency), color = colors.textPrimary)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Total", color = colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Text(FormatUtils.formatMoney(ord.total1000, ord.currency), color = colors.accent, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    }
                }
            }

            BusinessPage.AWAY_MESSAGE -> {
                AutoMessageEditor(
                    config = state.settings.awayMessage,
                    label = "Send away message",
                    scheduleOptions = listOf("Always send", "Custom schedule", "Outside business hours"),
                    onSave = { next -> onUpdateSettings { it.copy(awayMessage = next) }; onShowToast("Away message saved"); page = BusinessPage.TOOLS },
                )
            }

            BusinessPage.GREETING_MESSAGE -> {
                AutoMessageEditor(
                    config = state.settings.greetingMessage,
                    label = "Send greeting message",
                    scheduleOptions = listOf("First message", "After 14 days of inactivity"),
                    onSave = { next -> onUpdateSettings { it.copy(greetingMessage = next) }; onShowToast("Greeting message saved"); page = BusinessPage.TOOLS },
                )
            }

            BusinessPage.QUICK_REPLIES -> {
                Box(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(state.quickReplies, key = { it.id }) { qr ->
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.bgTile).clickable { editingQr = qr; page = BusinessPage.QUICK_REPLY_EDITOR }.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("/${qr.shortcut}", color = colors.accent, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                    Text(qr.message, color = colors.textPrimary, fontSize = 13.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                                IconButton(onClick = { onDeleteQuickReply(qr.id) }) { Icon(Icons.Filled.Delete, null, tint = colors.danger) }
                            }
                        }
                    }
                    FloatingActionButton(
                        onClick = { editingQr = null; page = BusinessPage.QUICK_REPLY_EDITOR },
                        containerColor = colors.accent,
                        contentColor = colors.onAccent,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                    ) { Icon(Icons.Filled.Add, null) }
                }
            }

            BusinessPage.QUICK_REPLY_EDITOR -> {
                var sc by remember(editingQr) { mutableStateOf(editingQr?.shortcut.orEmpty()) }
                var msg by remember(editingQr) { mutableStateOf(editingQr?.message.orEmpty()) }
                Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(sc, { sc = it }, label = { Text("Shortcut (without /)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(msg, { msg = it }, label = { Text("Message") }, minLines = 3, modifier = Modifier.fillMaxWidth())
                    Button(
                        onClick = { onSaveQuickReply(sc, msg, editingQr?.id); page = BusinessPage.QUICK_REPLIES },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) { Text("Save") }
                }
            }

            BusinessPage.LABELS -> {
                Box(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(state.labels, key = { it.id }) { lbl ->
                            val c = WhatNextColors.LABEL_PALETTE[lbl.colorIndex.mod(WhatNextColors.LABEL_PALETTE.size)]
                            val count = state.chats.count { lbl.id in it.labelIds }
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.bgTile).clickable { onFilterChatsByLabel(lbl.id) }.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Box(Modifier.size(18.dp).clip(CircleShape).background(c))
                                    Column {
                                        Text(lbl.name, color = colors.textPrimary, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
                                        Text("$count chat(s)", color = colors.textSecondary, fontSize = 12.sp)
                                    }
                                }
                                Row {
                                    IconButton(onClick = { editingLabel = lbl; page = BusinessPage.LABEL_EDITOR }) { Icon(Icons.Filled.Edit, null, tint = colors.textSecondary) }
                                    IconButton(onClick = { onDeleteLabel(lbl.id) }) { Icon(Icons.Filled.Delete, null, tint = colors.danger) }
                                }
                            }
                        }
                    }
                    FloatingActionButton(
                        onClick = { editingLabel = null; page = BusinessPage.LABEL_EDITOR },
                        containerColor = colors.accent,
                        contentColor = colors.onAccent,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                    ) { Icon(Icons.Filled.Add, null) }
                }
            }

            BusinessPage.LABEL_EDITOR -> {
                var name by remember(editingLabel) { mutableStateOf(editingLabel?.name.orEmpty()) }
                var colorIdx by remember(editingLabel) { mutableIntStateOf(editingLabel?.colorIndex ?: 0) }
                Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    OutlinedTextField(name, { name = it.take(100) }, label = { Text("Label name (${name.length}/100)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text("Label color", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    LazyVerticalGrid(columns = GridCells.Fixed(5), modifier = Modifier.fillMaxWidth().height(180.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        itemsIndexed(WhatNextColors.LABEL_PALETTE) { idx, c ->
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(c)
                                    .border(if (colorIdx == idx) 3.dp else 0.dp, colors.textPrimary, CircleShape)
                                    .clickable { colorIdx = idx },
                            )
                        }
                    }
                    Button(
                        onClick = { onSaveLabel(name, colorIdx, editingLabel?.id); page = BusinessPage.LABELS },
                        enabled = name.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) { Text("Save label") }
                }
            }

            BusinessPage.LISTS_CREATE -> {
                var listName by remember { mutableStateOf("") }
                var colorIdx by remember { mutableIntStateOf(0) }
                var pickedJids by remember { mutableStateOf(setOf<String>()) }
                Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(listName, { listName = it }, label = { Text("List name (e.g. Family, Work)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text("Included people & groups (${pickedJids.size})", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    LazyColumn(modifier = Modifier.weight(1f)) {
                        items(state.chats.filter { it.kind != ChatKind.CHANNEL && !it.metaAi }, key = { it.jid }) { chat ->
                            val sel = chat.jid in pickedJids
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable { pickedJids = if (sel) pickedJids - chat.jid else pickedJids + chat.jid }.padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    WhatNextAvatar(chat.title, chat.avatarSeed, size = 38.dp, isGroup = chat.kind == ChatKind.GROUP)
                                    Text(chat.title, color = colors.textPrimary, fontSize = 15.sp)
                                }
                                Checkbox(checked = sel, onCheckedChange = { pickedJids = if (sel) pickedJids - chat.jid else pickedJids + chat.jid }, colors = CheckboxDefaults.colors(checkedColor = colors.accent))
                            }
                        }
                    }
                    Button(
                        onClick = { onCreateCustomList(listName, colorIdx, pickedJids); onBack() },
                        enabled = listName.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) { Text("Create list") }
                }
            }

            BusinessPage.PAYMENTS -> {
                Column(modifier = Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Box(Modifier.size(84.dp).clip(CircleShape).background(colors.bgTile), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Payments, null, tint = colors.accent, modifier = Modifier.size(40.dp))
                    }
                    Spacer(Modifier.height(18.dp))
                    Text("Payments unavailable on linked devices", color = colors.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    Text("Send and manage WhatsApp Payments directly from your primary phone. Orders and business catalogs remain available here.", color = colors.textSecondary, fontSize = 14.sp)
                }
            }
        }
    }
}

@Composable
private fun AutoMessageEditor(
    config: AutoMessageConfig,
    label: String,
    scheduleOptions: List<String>,
    onSave: (AutoMessageConfig) -> Unit,
) {
    val colors = LocalWhatNextColors.current
    var enabled by remember(config) { mutableStateOf(config.enabled) }
    var text by remember(config) { mutableStateOf(config.text) }
    var schedule by remember(config) { mutableStateOf(config.schedule) }
    var recipients by remember(config) { mutableStateOf(config.recipients) }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            WhatNextSwitch(enabled) { enabled = it }
        }
        OutlinedTextField(text, { text = it }, label = { Text("Message text") }, minLines = 3, modifier = Modifier.fillMaxWidth())
        Text("Schedule", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        scheduleOptions.forEach { opt ->
            Row(modifier = Modifier.fillMaxWidth().clickable { schedule = opt }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = schedule == opt, onClick = { schedule = opt }, colors = RadioButtonDefaults.colors(selectedColor = colors.accent))
                Text(opt, color = colors.textPrimary, fontSize = 14.5.sp)
            }
        }
        Text("Recipients", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        listOf("Everyone", "Everyone not in address book", "Only send to…").forEach { opt ->
            Row(modifier = Modifier.fillMaxWidth().clickable { recipients = opt }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = recipients == opt, onClick = { recipients = opt }, colors = RadioButtonDefaults.colors(selectedColor = colors.accent))
                Text(opt, color = colors.textPrimary, fontSize = 14.5.sp)
            }
        }
        Button(
            onClick = { onSave(AutoMessageConfig(enabled, text, schedule, recipients)) },
            colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) { Text("Save") }
    }
}

@Composable
private fun ProductCardRow(p: BusinessProduct, onClick: () -> Unit) {
    val colors = LocalWhatNextColors.current
    val bmp = rememberAssetBitmap(p.assetName)
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.bgTile).clickable(onClick = onClick).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(58.dp).clip(RoundedCornerShape(8.dp)).background(colors.bgTileAlt), contentAlignment = Alignment.Center) {
            if (bmp != null) Image(bmp.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Icon(Icons.Filled.ShoppingBag, null, tint = colors.accent)
        }
        Column(Modifier.weight(1f)) {
            Text(p.name, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(p.description, color = colors.textSecondary, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val price = p.saleAmount1000 ?: p.priceAmount1000
                if (price != null) Text(FormatUtils.formatMoney(price, p.currency), color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                if (p.saleAmount1000 != null && p.priceAmount1000 != null) {
                    Text(FormatUtils.formatMoney(p.priceAmount1000, p.currency), color = colors.textFaint, fontSize = 12.sp, textDecoration = TextDecoration.LineThrough)
                }
            }
        }
    }
}

@Composable
private fun BizRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    val colors = LocalWhatNextColors.current
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(icon, contentDescription = null, tint = colors.accent, modifier = Modifier.size(23.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = colors.textPrimary, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
            if (subtitle.isNotBlank()) Text(subtitle, color = colors.textSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Filled.ChevronRight, null, tint = colors.textFaint)
    }
}

@Composable
private fun SectionLabel(text: String) {
    val colors = LocalWhatNextColors.current
    Text(text, color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp))
}

private fun defaultWeekHours(): List<BusinessHours> = listOf(
    "sunday", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday",
).map { d -> BusinessHours(d, if (d == "sunday") "closed" else "specific_hours", 480, 1200) }

private fun formatMinutes(m: Int): String = String.format("%02d:%02d", m / 60, m % 60)
