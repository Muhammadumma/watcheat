package com.whatnext.android.data

import com.whatnext.android.model.*
import com.whatnext.android.util.FormatUtils

/** Complete WhatNext demo dataset mirroring crates/gpui/src/model.rs features & surfaces. */
object DemoData {
    private val now: Long get() = System.currentTimeMillis() / 1000L

    fun buildState(base: AppState): AppState {
        val t = now
        val chats = listOf(
            Chat(
                jid = "6281234567890@s.whatsapp.net",
                title = "Nadia Pratama",
                kind = ChatKind.DM,
                subtitle = "online",
                preview = "Let's check the new GPUI build tonight!",
                timestamp = t - 120,
                unreadCount = 2,
                pinned = true,
                favorite = true,
                saved = true,
                online = true,
                about = "Designing calm interfaces",
                username = "nadiap",
                avatarSeed = FormatUtils.avatarSeedForJid("6281234567890@s.whatsapp.net"),
                labelIds = setOf("lbl-work"),
            ),
            Chat(
                jid = "120363012345678@g.us",
                title = "Rust Builders",
                kind = ChatKind.GROUP,
                subtitle = "Nadia, Bima, Sari, Rafi, You",
                preview = "Weekend coffee meetup poll is up!",
                previewSender = "Bima",
                timestamp = t - 600,
                unreadCount = 5,
                mentionCount = 1,
                pinned = true,
                saved = true,
                avatarSeed = FormatUtils.avatarSeedForJid("120363012345678@g.us"),
                labelIds = setOf("lbl-work"),
            ),
            Chat(
                jid = "13135550002@s.whatsapp.net",
                title = "Meta AI",
                kind = ChatKind.DM,
                subtitle = "Ask Meta AI anything",
                preview = "Try asking me to summarize your notes",
                timestamp = t - 1800,
                verified = true,
                metaAi = true,
                avatarSeed = 0,
            ),
            Chat(
                jid = "6289876543210@s.whatsapp.net",
                title = "Kopi Nusantara",
                kind = ChatKind.DM,
                subtitle = "Business Account",
                preview = "Your order #ORD-4821 is ready for pickup",
                timestamp = t - 3600,
                unreadCount = 1,
                verified = true,
                about = "Specialty Indonesian roastery since 2018",
                avatarSeed = FormatUtils.avatarSeedForJid("6289876543210@s.whatsapp.net"),
                labelIds = setOf("lbl-orders"),
            ),
            Chat(
                jid = "6285512345678@s.whatsapp.net",
                title = "Bima Santoso",
                kind = ChatKind.DM,
                subtitle = "last seen today at 16:40",
                preview = "Voice note (0:14)",
                previewDelivery = DeliveryState.READ,
                timestamp = t - 7200,
                favorite = true,
                saved = true,
                about = "Ship early, iterate calmly",
                avatarSeed = FormatUtils.avatarSeedForJid("6285512345678@s.whatsapp.net"),
            ),
            Chat(
                jid = "6287700112233@s.whatsapp.net",
                title = "Sari Wijaya",
                kind = ChatKind.DM,
                subtitle = "last seen yesterday",
                preview = "Thanks for the location pin!",
                timestamp = t - 86400,
                saved = true,
                archived = true,
                avatarSeed = FormatUtils.avatarSeedForJid("6287700112233@s.whatsapp.net"),
            ),
            Chat(
                jid = "6281100000001@s.whatsapp.net",
                title = "Private Vault",
                kind = ChatKind.DM,
                subtitle = "last seen today",
                preview = "Backup codes stored safely",
                timestamp = t - 12000,
                locked = true,
                saved = true,
                avatarSeed = FormatUtils.avatarSeedForJid("6281100000001@s.whatsapp.net"),
            ),
            Chat(
                jid = "120363999000111@newsletter",
                title = "WhatNext News",
                kind = ChatKind.CHANNEL,
                subtitle = "18.4K followers",
                preview = "WhatNext 0.3.1 for Android is live!",
                timestamp = t - 4200,
                unreadCount = 1,
                verified = true,
                avatarSeed = 2,
            ),
            Chat(
                jid = "120363999000222@newsletter",
                title = "My Devlog",
                kind = ChatKind.CHANNEL,
                subtitle = "342 followers",
                preview = "Release notes & screenshots posted",
                timestamp = t - 21600,
                avatarSeed = 4,
            ),
            Chat(
                jid = "120363888000111@g.us",
                title = "Open Source ID",
                kind = ChatKind.GROUP,
                subtitle = "Community announcements",
                preview = "Welcome to Open Source ID!",
                timestamp = t - 5400,
                isParent = true,
                avatarSeed = 5,
            ),
        )

        val nadiaJid = "6281234567890@s.whatsapp.net"
        val groupJid = "120363012345678@g.us"
        val bizJid = "6289876543210@s.whatsapp.net"
        val aiJid = "13135550002@s.whatsapp.net"
        val bimaJid = "6285512345678@s.whatsapp.net"
        val ch1Jid = "120363999000111@newsletter"
        val ch2Jid = "120363999000222@newsletter"

        val messages = mapOf(
            nadiaJid to listOf(
                Message("n0", nadiaJid, body = "Messages and calls are end-to-end encrypted. No one outside of this chat can read or listen to them.", timestamp = t - 36000, content = MessageContent.Notice(NoticeKind.ENCRYPTION)),
                Message("n1", nadiaJid, sender = "Nadia Pratama", senderJid = nadiaJid, body = "Hey! Have you tested the *native Android port* of WhatNext yet?", timestamp = t - 3600, fromMe = false),
                Message("n2", nadiaJid, body = "Yes! Running the real Rust `backend` & `core` via JNI with Jetpack Compose.", timestamp = t - 3400, fromMe = true, delivery = DeliveryState.READ, quotedId = "n1", quotedSender = "Nadia Pratama", quotedBody = "Hey! Have you tested the native Android port of WhatNext yet?", reactions = listOf(ReactionCount("🔥", 1))),
                Message("n3", nadiaJid, sender = "Nadia Pratama", senderJid = nadiaJid, body = "Golden hour lake photo from the design pass", timestamp = t - 2900, fromMe = false, content = MessageContent.Media(MediaKind.PHOTO, caption = "Golden hour lake photo from the design pass", assetName = "demo-photo.jpg", width = 600, height = 400)),
                Message("n4", nadiaJid, body = "Check out the video poster preview too", timestamp = t - 2500, fromMe = true, delivery = DeliveryState.READ, content = MessageContent.Media(MediaKind.VIDEO, caption = "Morning coast clip", seconds = 24, assetName = "demo-video-poster.jpg", width = 600, height = 400), starred = true),
                Message("n5", nadiaJid, sender = "Nadia Pratama", senderJid = nadiaJid, body = "https://github.com/t3z4/WhatNext", timestamp = t - 1800, fromMe = false, linkPreview = LinkPreview("WhatNext", "An unofficial native WhatsApp client written in Rust.", "https://github.com/t3z4/WhatNext")),
                Message("n6", nadiaJid, sender = "Nadia Pratama", senderJid = nadiaJid, body = "Here is a view-once preview", timestamp = t - 900, fromMe = false, viewOnce = true, content = MessageContent.Media(MediaKind.PHOTO, caption = "View once photo")),
                Message("n7", nadiaJid, sender = "Nadia Pratama", senderJid = nadiaJid, body = "Let's check the new GPUI build tonight!", timestamp = t - 120, fromMe = false, reactions = listOf(ReactionCount("❤️", 1))),
            ),
            groupJid to listOf(
                Message("g0", groupJid, body = "Messages and calls are end-to-end encrypted.", timestamp = t - 86400, content = MessageContent.Notice(NoticeKind.ENCRYPTION)),
                Message("g1", groupJid, sender = "Bima Santoso", senderJid = bimaJid, body = "Weekend coffee meetup?", timestamp = t - 7200, pinned = true, content = MessageContent.Poll(question = "Where should we meet this Saturday?", options = listOf(PollOption("Kopi Nusantara", 5), PollOption("Roastery Lab", 3), PollOption("Outdoor Park", 2)), multiple = true, myVotes = listOf(0))),
                Message("g2", groupJid, sender = "Nadia Pratama", senderJid = nadiaJid, body = "WhatNext Android Demo", timestamp = t - 5400, content = MessageContent.Event(name = "WhatNext Mobile Review", description = "Walk through dark & light themes, Compose bubbles, and JNI bridge.", startTime = t + 86400, endTime = t + 90000, location = "Jakarta HQ / Online", joinLink = "https://whatnext.app/call/review", scheduledCall = true, extraGuests = true, myRsvp = EventRsvp.GOING, going = 6, maybe = 2, notGoing = 0)),
                Message("g3", groupJid, sender = "Sari Wijaya", senderJid = "6287700112233@s.whatsapp.net", body = "Monas Park", timestamp = t - 3800, content = MessageContent.Location("Monas Park, Central Jakarta", -6.175392, 106.827153)),
                Message("g4", groupJid, sender = "Rafi", senderJid = "6282299988877@s.whatsapp.net", body = "Contact card", timestamp = t - 2800, content = MessageContent.Contact("Nadia Pratama", "+62 812-3456-7890")),
                Message("g5", groupJid, sender = "Bima Santoso", senderJid = bimaJid, body = "Here is the PDF spec:", timestamp = t - 1800, forwarded = true, forwardingScore = 6, content = MessageContent.Media(MediaKind.DOCUMENT, fileName = "whatnext-android-spec.pdf", pageCount = 12, sizeBytes = 1_450_000)),
                Message("g6", groupJid, sender = "Bima Santoso", senderJid = bimaJid, body = "@You Weekend coffee meetup poll is up!", timestamp = t - 600, mentions = listOf("You")),
            ),
            bizJid to listOf(
                Message("b0", bizJid, body = "This business uses a secure service from Meta to manage this chat.", timestamp = t - 40000, content = MessageContent.Notice(NoticeKind.BUSINESS)),
                Message("b1", bizJid, sender = "Kopi Nusantara", senderJid = bizJid, body = "Browse our fresh single-origin roasts:", timestamp = t - 14400, content = MessageContent.Carousel("Featured Roasts", listOf(
                    CarouselCard("Gayo Highland", "Caramel, dark cocoa, bright citrus", thumbnailB64 = null, buttons = listOf("View Product")),
                    CarouselCard("Toraja Sapan", "Spice, brown sugar, velvety finish", thumbnailB64 = null, buttons = listOf("View Product")),
                ))),
                Message("b2", bizJid, sender = "Kopi Nusantara", senderJid = bizJid, body = "Choose how you'd like to receive your beans:", timestamp = t - 9000, content = MessageContent.Buttons(footer = "Kopi Nusantara", flavor = "Buttons", buttons = listOf(
                    InteractiveButton("btn_pickup", "Store Pickup", 0),
                    InteractiveButton("btn_delivery", "Express Delivery", 1),
                    InteractiveButton("btn_site", "Open Menu", 2, ButtonAction("Url", "https://example.com")),
                ))),
                Message("b3", bizJid, sender = "Kopi Nusantara", senderJid = bizJid, body = "Order #ORD-4821", timestamp = t - 3600, content = MessageContent.Order("ORD-4821", "tok_demo_4821", 2, 24000, "USD", "ACCEPTED")),
            ),
            aiJid to listOf(
                Message("a0", aiJid, body = "Messages are generated by AI. Verify important information.", timestamp = t - 20000, content = MessageContent.Notice(NoticeKind.META_AI)),
                Message("a1", aiJid, body = "Summarize what changed in WhatNext 0.3.1", timestamp = t - 2000, fromMe = true, delivery = DeliveryState.READ),
                Message("a2", aiJid, sender = "Meta AI", senderJid = aiJid, body = "WhatNext 0.3.1 ships the *GPUI-aligned interface*, _native dark & light token parity_, multi-account slots, encrypted local archive, channels, communities, polls, events, and a Rust JNI WhatsApp backend.", timestamp = t - 1800, fromMe = false),
            ),
            bimaJid to listOf(
                Message("bm1", bimaJid, body = "Quick voice memo on the build script", timestamp = t - 7200, fromMe = true, delivery = DeliveryState.READ, content = MessageContent.Media(MediaKind.VOICE, seconds = 14, waveform = listOf(0.2f, 0.4f, 0.8f, 0.6f, 0.3f, 0.9f, 0.7f, 0.5f, 0.4f, 0.85f, 0.65f, 0.3f, 0.5f, 0.75f, 0.9f, 0.4f, 0.25f, 0.6f, 0.45f, 0.2f))),
            ),
            ch1Jid to listOf(
                Message("c1", ch1Jid, serverId = 101L, sender = "WhatNext News", body = "WhatNext 0.3.1 for Android is live! Enjoy pixel-faithful dark & light themes, QR pairing, phone pairing code, and full rich message support.", timestamp = t - 4200, viewsCount = 4820L, reactions = listOf(ReactionCount("❤️", 142), ReactionCount("🔥", 88))),
            ),
            ch2Jid to listOf(
                Message("c2", ch2Jid, serverId = 201L, sender = "My Devlog", body = "Release notes & screenshots posted. Built with Rust 1.100 + Jetpack Compose.", timestamp = t - 21600, fromMe = true, viewsCount = 193L, reactions = listOf(ReactionCount("👍", 24))),
            ),
        )

        val statuses = listOf(
            StatusPost("s_me", "me", "My status", "Building WhatNext for Android 🚀", timestamp = t - 1800, fromMe = true, backgroundArgb = 0xFF005C4BL, viewers = listOf("Nadia Pratama", "Bima Santoso", "Sari Wijaya")),
            StatusPost("s1", nadiaJid, "Nadia Pratama", "Lake sunset before the evening sprint", timestamp = t - 3600, isPhoto = true, assetName = "demo-photo.jpg", seen = false),
            StatusPost("s2", bimaJid, "Bima Santoso", "Coastal morning ride", timestamp = t - 9000, isPhoto = true, assetName = "demo-video-poster.jpg", seen = false),
            StatusPost("s3", "6287700112233@s.whatsapp.net", "Sari Wijaya", "Coffee first, code second ☕", timestamp = t - 28800, backgroundArgb = 0xFF6D3FC9L, seen = true),
        )

        val channels = listOf(
            Channel(ch1Jid, "WhatNext News", "Official release notes & tips for WhatNext.", 18_400L, verified = true, role = ChannelRole.FOLLOWER, inviteCode = "whatnext-news", createdAt = t - 86400L * 180, lastPost = "WhatNext 0.3.1 for Android is live!", unread = 1),
            Channel(ch2Jid, "My Devlog", "Personal engineering journal & build logs.", 342L, verified = false, role = ChannelRole.OWNER, inviteCode = "my-devlog", createdAt = t - 86400L * 60, lastPost = "Release notes & screenshots posted", adminCount = 1, followerSample = listOf("Nadia Pratama", "Bima Santoso", "Sari Wijaya")),
        )

        val directory = listOf(
            Channel("120363999000333@newsletter", "Rust Weekly", "Curated Rust news, crates, and deep dives.", 94_200L, verified = true, role = ChannelRole.GUEST),
            Channel("120363999000444@newsletter", "Android Developers", "Latest Jetpack Compose & Kotlin updates.", 310_000L, verified = true, role = ChannelRole.GUEST),
            Channel("120363999000555@newsletter", "Design Systems Daily", "Tokens, contrast, and calm typography.", 41_500L, verified = false, role = ChannelRole.GUEST),
        )

        val communities = listOf(
            Community(
                jid = "120363888000111@g.us",
                name = "Open Source ID",
                description = "Indonesian developers building open-source tools in Rust, Kotlin, and Web.",
                participantCount = 412,
                subgroups = listOf(
                    CommunitySubgroup("120363888000111@g.us", "Announcements", 412, isDefault = true, unread = 1),
                    CommunitySubgroup(groupJid, "Rust Builders", 128, isGeneral = true, unread = 5),
                    CommunitySubgroup("120363888000222@g.us", "Mobile & Compose", 94),
                ),
            ),
        )

        val calls = listOf(
            CallLogEntry("cl1", nadiaJid, "Nadia Pratama", video = true, outgoing = false, missed = false, durationSecs = 742, startedAt = t - 10800),
            CallLogEntry("cl2", bimaJid, "Bima Santoso", video = false, outgoing = false, missed = true, durationSecs = 0, startedAt = t - 28800),
            CallLogEntry("cl3", groupJid, "Rust Builders", video = true, outgoing = true, missed = false, durationSecs = 1890, startedAt = t - 86400),
            CallLogEntry("cl4", bizJid, "Kopi Nusantara", video = false, outgoing = true, missed = false, durationSecs = 95, startedAt = t - 172800),
        )

        val labels = listOf(
            ChatLabel("lbl-work", "Work", colorIndex = 0),
            ChatLabel("lbl-orders", "Orders", colorIndex = 2),
        )

        val quickReplies = listOf(
            QuickReply("qr1", "thanks", "Thank you for reaching out! We'll get back to you shortly.", listOf("ty", "reply"), 14),
            QuickReply("qr2", "hours", "We are open Mon–Sat, 08:00 to 20:00 WIB.", listOf("open", "schedule"), 9),
        )

        val bizProfile = BusinessProfile(
            description = "Specialty Indonesian coffee roastery serving single-origin beans roasted fresh every morning.",
            email = "hello@kopinusantara.example",
            websites = listOf("https://kopinusantara.example"),
            categories = listOf(BusinessCategory("coffee", "Coffee Shop"), BusinessCategory("roaster", "Roastery")),
            address = "Jl. Senopati No. 42, South Jakarta",
            hoursTimezone = "Asia/Jakarta",
            hours = listOf(
                BusinessHours("monday", "specific_hours", 480, 1200),
                BusinessHours("tuesday", "specific_hours", 480, 1200),
                BusinessHours("wednesday", "specific_hours", 480, 1200),
                BusinessHours("thursday", "specific_hours", 480, 1200),
                BusinessHours("friday", "specific_hours", 480, 1260),
                BusinessHours("saturday", "specific_hours", 540, 1260),
                BusinessHours("sunday", "closed"),
            ),
        )

        val products = listOf(
            BusinessProduct("p1", "Gayo Highland 250g", "Washed Arabica with caramel, cocoa, and bright citrus finish.", 14000, 12000, "USD", assetName = "demo-photo.jpg"),
            BusinessProduct("p2", "Toraja Sapan 250g", "Semi-washed Arabica with warm spice and brown sugar notes.", 15000, null, "USD", assetName = "demo-video-poster.jpg"),
            BusinessProduct("p3", "House Espresso Blend", "Balanced nutty body ideal for espresso and milk drinks.", 11500, 9900, "USD"),
        )

        val order = OrderDetails(
            orderId = "ORD-4821",
            items = listOf(
                OrderItem("Gayo Highland 250g", 12000, "USD", 1, "Whole Bean"),
                OrderItem("Toraja Sapan 250g", 15000, "USD", 1, "Pour Over"),
            ),
            subtotal1000 = 27000,
            total1000 = 24000,
            currency = "USD",
        )

        return base.copy(
            isDemo = true,
            isLinked = true,
            connectPhase = ConnectPhase.QR,
            connectionBanner = ConnectionBannerState.ONLINE,
            ownProfile = OwnProfileState(name = "Alex Rivera", jid = "628000111222@s.whatsapp.net", about = "Building calm native software", username = "alexr"),
            chats = chats,
            messagesByChat = messages,
            statuses = statuses,
            channels = channels,
            directoryChannels = directory,
            communities = communities,
            calls = calls,
            labels = labels,
            quickReplies = quickReplies,
            groupMembers = mapOf(
                groupJid to listOf(
                    GroupMember("me", "You", isAdmin = true, label = "Maintainer"),
                    GroupMember(nadiaJid, "Nadia Pratama", isAdmin = true, label = "Design"),
                    GroupMember(bimaJid, "Bima Santoso", isAdmin = false),
                    GroupMember("6287700112233@s.whatsapp.net", "Sari Wijaya", isAdmin = false),
                    GroupMember("6282299988877@s.whatsapp.net", "Rafi", isAdmin = false),
                ),
            ),
            groupInviteLinks = mapOf(groupJid to "https://chat.whatsapp.com/DemoRustBuilders"),
            groupJoinRequests = mapOf(groupJid to listOf("6289911122233@s.whatsapp.net" to "Dina Putri")),
            businessProfiles = mapOf(bizJid to bizProfile),
            businessCatalogs = mapOf(bizJid to products),
            businessCollections = mapOf(bizJid to listOf(BusinessCollection("col1", "Single Origin", products.take(2)))),
            orderDetails = mapOf("ORD-4821" to order),
            orders = listOf(order),
            broadcastLists = listOf(
                BroadcastList("bc1", "Weekend Crew", listOf(nadiaJid, bimaJid, "6287700112233@s.whatsapp.net")),
            ),
            groupPermissions = mapOf(groupJid to GroupPermissions(approvalRequired = true, allowAdminReports = true)),
            ownBusinessProfile = bizProfile.copy(
                description = "Indie software studio building calm native apps.",
                email = "hello@whatnext.app",
                websites = listOf("https://github.com/t3z4/WhatNext"),
                categories = listOf(BusinessCategory("tech", "Software & Tech")),
                address = "Remote Worldwide",
            ),
        )
    }
}
