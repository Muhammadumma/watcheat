package com.whatnext.android.model

import androidx.compose.runtime.Immutable
import com.whatnext.android.i18n.AppLocale
import com.whatnext.android.ui.theme.CustomThemeConfig
import com.whatnext.android.ui.theme.ThemeMode

enum class ChatKind { DM, GROUP, CHANNEL, BROADCAST }
enum class DeliveryState { SENDING, FAILED, SENT, DELIVERED, READ }
enum class MediaKind { PHOTO, VIDEO, VOICE, AUDIO, DOCUMENT, STICKER }
enum class EventRsvp { GOING, MAYBE, NOT_GOING }
enum class NoticeKind { ENCRYPTION, BUSINESS, META_AI, ONE_TIME_CODE }
enum class ChannelRole { GUEST, FOLLOWER, ADMIN, OWNER }
enum class PinDuration(val label: String, val wire: String) {
    HOURS_24("24 hours", "Hours24"),
    DAYS_7("7 days", "Days7"),
    DAYS_30("30 days", "Days30"),
}
enum class DisappearingTimer(val secs: Int, val label: String) {
    OFF(0, "Off"),
    HOURS_24(86_400, "24 hours"),
    DAYS_7(604_800, "7 days"),
    DAYS_90(7_776_000, "90 days");
    companion object {
        fun fromSecs(secs: Int): DisappearingTimer = entries.firstOrNull { it.secs == secs } ?: OFF
    }
}

enum class MainTab { CHATS, UPDATES, STUDIO, TOOLS, COMMUNITIES, CALLS }
enum class ContactNameFormat(val label: String) {
    SAVED_NAME("Saved name"),
    PROFILE_NAME("WhatsApp profile name"),
    PHONE_NUMBER("Phone number"),
    SAVED_WITH_PROFILE("Saved + profile name"),
}
enum class StatusSourceKind(val label: String) {
    CONNECTED_WHATSAPP("Connected WhatsApp"),
    USER_SELECTED("Selected by you"),
    LOCALLY_SAVED("Saved locally"),
}
enum class MediaDownloadState { NONE, DOWNLOADING, CACHED, PREVIEW_ONLY, FAILED }
enum class ChatFilter { ALL, UNREAD, FAVORITES, GROUPS }
enum class SearchFilter { ALL, PHOTOS, VIDEOS, LINKS, GIFS, AUDIO, DOCUMENTS, POLLS }
enum class ConnectPhase { LOADING, QR, PHONE, PASSKEY, SYNCING, FAILED }
enum class ConnectionBannerState { ONLINE, OFFLINE, RECONNECTING, SYNC_PAUSED, CRASHED, BANNED }
enum class CallPhase { NONE, INCOMING, RINGING, CONNECTING, ACTIVE, ENDED }
enum class BugSeverity { INFO, WARNING, ERROR, CRITICAL }
enum class BugState { NEW, SEEN, REPORTED, FIXED }

@Immutable
data class QrMatrix(val size: Int, val modules: String) {
    fun isDark(x: Int, y: Int): Boolean {
        if (x < 0 || y < 0 || x >= size || y >= size) return false
        val idx = y * size + x
        return idx < modules.length && modules[idx] == '1'
    }
}

@Immutable
data class PollOption(val label: String, val votes: Int)

@Immutable
data class ButtonAction(val type: String, val value: String) // Url | Call | CopyCode

@Immutable
data class InteractiveButton(val id: String, val text: String, val index: Int = 0, val action: ButtonAction? = null)

@Immutable
data class ListMsgRow(val id: String, val title: String, val description: String = "")

@Immutable
data class ListMsgSection(val title: String, val rows: List<ListMsgRow>)

@Immutable
data class CarouselCard(
    val title: String,
    val body: String,
    val imageLabel: String? = null,
    val thumbnailB64: String? = null,
    val buttons: List<String> = emptyList(),
)

@Immutable
data class LinkPreview(
    val title: String,
    val description: String,
    val url: String,
    val thumbnailB64: String? = null,
)

@Immutable
data class ReactionCount(val emoji: String, val count: Int)

@Immutable
sealed interface MessageContent {
    data object Text : MessageContent
    data class Poll(
        val question: String,
        val options: List<PollOption>,
        val multiple: Boolean = false,
        val myVotes: List<Int> = emptyList(),
        val correct: Int? = null,
    ) : MessageContent

    data class Event(
        val name: String,
        val description: String = "",
        val startTime: Long = 0L,
        val endTime: Long = 0L,
        val location: String = "",
        val joinLink: String = "",
        val scheduledCall: Boolean = false,
        val extraGuests: Boolean = false,
        val canceled: Boolean = false,
        val myRsvp: EventRsvp? = null,
        val going: Int = 0,
        val maybe: Int = 0,
        val notGoing: Int = 0,
    ) : MessageContent

    data class Location(val name: String, val latitude: Double, val longitude: Double) : MessageContent

    data class Order(
        val orderId: String,
        val token: String,
        val itemCount: Int,
        val totalAmount1000: Long,
        val currency: String,
        val status: String,
    ) : MessageContent

    data class Product(
        val title: String,
        val description: String,
        val priceAmount1000: Long?,
        val currency: String,
        val retailerId: String = "",
        val url: String = "",
        val catalogTitle: String = "",
        val footer: String = "",
        val thumbnailB64: String? = null,
    ) : MessageContent

    data class Contact(val name: String, val phone: String) : MessageContent

    data class Carousel(val body: String, val cards: List<CarouselCard>) : MessageContent

    data class Buttons(
        val footer: String = "",
        val flavor: String = "Buttons",
        val buttons: List<InteractiveButton>,
    ) : MessageContent

    data class ListMsg(
        val description: String = "",
        val buttonLabel: String = "Options",
        val footer: String = "",
        val sections: List<ListMsgSection>,
    ) : MessageContent

    data class Media(
        val mediaKind: MediaKind,
        val caption: String = "",
        val seconds: Int = 0,
        val sizeBytes: Long = 0L,
        val localPath: String? = null,
        val assetName: String? = null,
        val fileName: String? = null,
        val pageCount: Int? = null,
        val width: Int? = null,
        val height: Int? = null,
        val gifPlayback: Boolean = false,
        val videoNote: Boolean = false,
        val stickerAnimated: Boolean = false,
        val stickerLottie: Boolean = false,
        val waveform: List<Float> = emptyList(),
        val downloadState: MediaDownloadState = MediaDownloadState.NONE,
        val mediaError: String? = null,
        val mediaSha256: String? = null,
    ) : MessageContent

    data class Other(val label: String) : MessageContent
    data class Unsupported(val label: String) : MessageContent
    data object Unavailable : MessageContent
    data class Notice(val noticeKind: NoticeKind) : MessageContent
}

@Immutable
data class Chat(
    val jid: String,
    val title: String,
    val kind: ChatKind = ChatKind.DM,
    val subtitle: String = "",
    val preview: String = "",
    val previewSender: String? = null,
    val previewDelivery: DeliveryState? = null,
    val timestamp: Long = 0L,
    val unreadCount: Int = 0,
    val mentionCount: Int = 0,
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val muted: Boolean = false,
    val muteUntil: Long = 0L,
    val favorite: Boolean = false,
    val locked: Boolean = false,
    val blocked: Boolean = false,
    val saved: Boolean = false,
    val verified: Boolean = false,
    val metaAi: Boolean = false,
    val own: Boolean = false,
    val typing: Boolean = false,
    val online: Boolean = false,
    val lastSeen: Long? = null,
    val savedContactName: String? = null,
    val deviceContactName: String? = null,
    val pushName: String? = null,
    val businessName: String? = null,
    val customDisplayName: String? = null,
    val phoneNumber: String? = null,
    val about: String? = null,
    val username: String? = null,
    val avatarSeed: Int = 0,
    val photoB64: String? = null,
    val disappearingSecs: Int = 0,
    val parentJid: String? = null,
    val isParent: Boolean = false,
    val labelIds: Set<String> = emptySet(),
    val draft: String = "",
)

@Immutable
data class Message(
    val id: String,
    val chatJid: String,
    val serverId: Long? = null,
    val sender: String? = null,
    val senderJid: String? = null,
    val body: String = "",
    val timestamp: Long = 0L,
    val fromMe: Boolean = false,
    val content: MessageContent = MessageContent.Text,
    val delivery: DeliveryState? = null,
    val reactions: List<ReactionCount> = emptyList(),
    val myReaction: String? = null,
    val viewsCount: Long? = null,
    val quotedId: String? = null,
    val quotedSender: String? = null,
    val quotedBody: String? = null,
    val linkPreview: LinkPreview? = null,
    val edited: Boolean = false,
    val revoked: Boolean = false,
    val forwarded: Boolean = false,
    val forwardingScore: Int = 0,
    val starred: Boolean = false,
    val pinned: Boolean = false,
    val kept: Boolean = false,
    val viewOnce: Boolean = false,
    val expiresAt: Long = 0L,
    val mentions: List<String> = emptyList(),
    val thumbnailB64: String? = null,
    val commentParentId: String? = null,
    val mediaRefJson: String? = null,
    val labelIds: Set<String> = emptySet(),
)

@Immutable
data class StatusPost(
    val id: String,
    val authorJid: String,
    val authorName: String,
    val body: String = "",
    val timestamp: Long = 0L,
    val fromMe: Boolean = false,
    val isVideo: Boolean = false,
    val isPhoto: Boolean = false,
    val assetName: String? = null,
    val localPath: String? = null,
    val mimeType: String? = null,
    val durationMs: Long = 0L,
    val mediaLoading: Boolean = false,
    val mediaState: MediaDownloadState = MediaDownloadState.NONE,
    val mediaError: String? = null,
    val mediaRefJson: String? = null,
    val mediaSha256: String? = null,
    val sourceKind: StatusSourceKind = StatusSourceKind.CONNECTED_WHATSAPP,
    val thumbnailB64: String? = null,
    val backgroundArgb: Long? = null,
    val fontStyle: Int = 0,
    val seen: Boolean = false,
    val muted: Boolean = false,
    val reactions: List<ReactionCount> = emptyList(),
    val myReaction: String? = null,
    val viewers: List<String> = emptyList(),
)

@Immutable
data class Channel(
    val jid: String,
    val name: String,
    val description: String = "",
    val followers: Long = 0L,
    val verified: Boolean = false,
    val role: ChannelRole = ChannelRole.FOLLOWER,
    val muted: Boolean = false,
    val followerMuted: Boolean = false,
    val inviteCode: String? = null,
    val createdAt: Long = 0L,
    val lastPost: String = "",
    val unread: Int = 0,
    val adminCount: Int? = null,
    val followerSample: List<String> = emptyList(),
)

@Immutable
data class CommunitySubgroup(
    val jid: String,
    val subject: String,
    val participantCount: Int? = null,
    val isDefault: Boolean = false,
    val isGeneral: Boolean = false,
    val unread: Int = 0,
)

@Immutable
data class Community(
    val jid: String,
    val name: String,
    val description: String = "",
    val participantCount: Int = 0,
    val subgroups: List<CommunitySubgroup> = emptyList(),
)

@Immutable
data class CallLogEntry(
    val id: String,
    val chatJid: String,
    val displayName: String,
    val video: Boolean = false,
    val outgoing: Boolean = false,
    val missed: Boolean = false,
    val durationSecs: Int = 0,
    val startedAt: Long = 0L,
)

@Immutable
data class ActiveCall(
    val callId: String,
    val chatJid: String,
    val displayName: String,
    val video: Boolean = false,
    val incoming: Boolean = false,
    val phase: CallPhase = CallPhase.NONE,
    val seconds: Int = 0,
    val muted: Boolean = false,
    val speaker: Boolean = false,
    val cameraOn: Boolean = false,
    val reason: String? = null,
)

@Immutable
data class GroupMember(
    val jid: String,
    val name: String,
    val isAdmin: Boolean = false,
    val label: String? = null,
)

@Immutable
data class BusinessCategory(val id: String, val name: String)

@Immutable
data class BusinessHours(
    val day: String,
    val mode: String,
    val openMinutes: Int? = null,
    val closeMinutes: Int? = null,
)

@Immutable
data class BusinessProfile(
    val description: String = "",
    val email: String? = null,
    val websites: List<String> = emptyList(),
    val categories: List<BusinessCategory> = emptyList(),
    val address: String? = null,
    val hoursTimezone: String? = null,
    val hours: List<BusinessHours> = emptyList(),
)

@Immutable
data class BusinessProduct(
    val id: String,
    val name: String,
    val description: String = "",
    val priceAmount1000: Long? = null,
    val saleAmount1000: Long? = null,
    val currency: String = "USD",
    val availability: String = "IN_STOCK",
    val hidden: Boolean = false,
    val imageUrl: String? = null,
    val assetName: String? = null,
)

@Immutable
data class BusinessCollection(val id: String, val name: String, val products: List<BusinessProduct>)

@Immutable
data class OrderItem(
    val name: String,
    val priceAmount1000: Long,
    val currency: String,
    val quantity: Int,
    val variant: String = "",
)

@Immutable
data class OrderDetails(
    val orderId: String,
    val items: List<OrderItem>,
    val subtotal1000: Long,
    val total1000: Long,
    val currency: String,
)

@Immutable
data class ChatLabel(
    val id: String,
    val name: String,
    val colorIndex: Int = 0,
    val listType: Int? = 5,
)

@Immutable
data class QuickReply(
    val id: String,
    val shortcut: String,
    val message: String,
    val keywords: List<String> = emptyList(),
    val count: Int = 0,
)

@Immutable
data class OwnProfileState(
    val name: String = "You",
    val jid: String = "",
    val lid: String = "",
    val about: String = "Hey there! I am using P Life.",
    val username: String? = null,
    val photoB64: String? = null,
)

@Immutable
data class BugIssue(
    val fingerprint: String,
    val subsystem: String,
    val operation: String,
    val message: String,
    val severity: BugSeverity = BugSeverity.ERROR,
    val state: BugState = BugState.NEW,
    val count: Int = 1,
    val firstSeen: Long = 0L,
    val lastSeen: Long = 0L,
)

enum class FontSizePreset(val label: String, val scale: Float) {
    SMALL("Small", 0.9f),
    MEDIUM("Medium", 1.0f),
    LARGE("Large", 1.15f),
}

enum class AppIconPreset(val label: String, val colorHex: Long) {
    CLASSIC("Classic Green", 0xFF21C063L),
    DARK("Obsidian", 0xFF161717L),
    TEAL("Deep Teal", 0xFF00A884L),
    MINIMAL("Minimal Light", 0xFFFFFFFFL),
}

enum class StatusAudienceMode(val label: String) {
    CONTACTS("My contacts"),
    EXCEPT("My contacts except…"),
    SHARE_WITH("Only share with…"),
    CLOSE_FRIENDS("Close friends"),
}

enum class UpdateCheckState { IDLE, CHECKING, UP_TO_DATE, AVAILABLE, DOWNLOADING, READY, FAILED }

@Immutable
data class CartItem(
    val businessJid: String,
    val product: BusinessProduct,
    val quantity: Int,
)

@Immutable
data class AutoMessageConfig(
    val enabled: Boolean = false,
    val text: String = "",
    val schedule: String = "Always send",
    val recipients: String = "Everyone",
)

@Immutable
data class BroadcastList(
    val id: String,
    val name: String,
    val recipientJids: List<String>,
    val createdAt: Long = System.currentTimeMillis() / 1000L,
)

@Immutable
data class GroupPermissions(
    val announceOnly: Boolean = false,
    val editInfoLocked: Boolean = false,
    val approvalRequired: Boolean = false,
    val memberAddAdminsOnly: Boolean = false,
    val memberLinkAdminsOnly: Boolean = false,
    val limitSharing: Boolean = false,
    val allowAdminReports: Boolean = true,
)

@Immutable
data class NotificationPrefs(
    val tone: String = "Default",
    val vibrate: Boolean = true,
    val highPriority: Boolean = true,
    val reactionNotifications: Boolean = true,
)

@Immutable
data class AppSettings(
    val activeSlot: String = "android",
    val storedSlots: List<String> = listOf("android"),
    val themeMode: ThemeMode = ThemeMode.DARK,
    val customTheme: CustomThemeConfig = CustomThemeConfig(),
    val locale: AppLocale = AppLocale.EN,
    val fontSize: FontSizePreset = FontSizePreset.MEDIUM,
    val appIcon: AppIconPreset = AppIconPreset.CLASSIC,
    val wallpaperDoodle: Boolean = true,
    val wallpaperDimming: Float = 0.0f,
    val enterToSend: Boolean = true,
    val spellCheck: Boolean = true,
    val replaceEmoji: Boolean = true,
    val autoplayMedia: Boolean = true,
    val keepChatsArchived: Boolean = true,
    val notificationsEnabled: Boolean = true,
    val notificationSound: Boolean = true,
    val messagePreview: Boolean = true,
    val notifMessages: Boolean = true,
    val notifMedia: Boolean = true,
    val notifStatus: Boolean = true,
    val notifExports: Boolean = true,
    val notifApp: Boolean = true,
    val autoDownloadMedia: Boolean = true,
    val mediaRetentionDays: Int = 0, // 0 = keep forever
    val msgNotif: NotificationPrefs = NotificationPrefs(),
    val groupNotif: NotificationPrefs = NotificationPrefs(),
    val callNotif: NotificationPrefs = NotificationPrefs(tone = "WhatsApp Ring"),
    val animationsEnabled: Boolean = true,
    val hdMediaDefault: Boolean = false,
    val cacheCapMb: Int = 512,
    val debugLogging: Boolean = false,
    val securityNotifications: Boolean = true,
    val hideLockedChats: Boolean = false,
    val defaultDisappearingSecs: Int = 0,
    val privacyLastSeen: String = "everyone",
    val privacyOnline: String = "everyone",
    val privacyProfilePhoto: String = "everyone",
    val privacyAbout: String = "everyone",
    val privacyStatus: String = "contacts",
    val privacyGroups: String = "everyone",
    val privacyCalls: String = "everyone",
    val privacyExceptions: Map<String, Set<String>> = emptyMap(),
    val statusAudienceMode: StatusAudienceMode = StatusAudienceMode.CONTACTS,
    val statusAudienceJids: Set<String> = emptySet(),
    val readReceipts: Boolean = true,
    val typingIndicators: Boolean = true,
    val broadcastOwnPresence: Boolean = true,
    val contactNameFormat: ContactNameFormat = ContactNameFormat.SAVED_NAME,
    val hideSensitivePreviews: Boolean = false,
    val biometricLockEnabled: Boolean = false,
    val autoLockTimeoutSecs: Int = 0,
    val twoStepEnabled: Boolean = false,
    val emailAddress: String = "",
    val awayMessage: AutoMessageConfig = AutoMessageConfig(
        enabled = false,
        text = "Thank you for your message. We're unavailable right now, but will respond as soon as possible.",
    ),
    val greetingMessage: AutoMessageConfig = AutoMessageConfig(
        enabled = false,
        text = "Welcome! Thanks for reaching out. How can we help you today?",
    ),
)

@Immutable
data class StagedPhoto(
    val id: String,
    val uriString: String,
    val isVideo: Boolean = false,
    val isGif: Boolean = false,
    val hd: Boolean = false,
    val viewOnce: Boolean = false,
    val caption: String = "",
    val rotationQuarter: Int = 0,
)

@Immutable
data class AppState(
    val isDemo: Boolean = false,
    val isLinked: Boolean = false,
    val isLocalOnly: Boolean = false,
    val hasSavedSession: Boolean = false,
    val isRequestingPairCode: Boolean = false,
    val pairError: String? = null,
    val whatsappServerReady: Boolean = false,
    val savedContacts: List<Pair<String, String>> = emptyList(),
    val isAppLocked: Boolean = false,
    val hasAppLockPin: Boolean = false,
    val hasChatLockPin: Boolean = false,
    val connectPhase: ConnectPhase = ConnectPhase.QR,
    val connectionBanner: ConnectionBannerState = ConnectionBannerState.ONLINE,
    val syncPercent: Int? = null,
    val isSyncingHistory: Boolean = false,
    val chatsWithMoreHistory: Set<String> = emptySet(),
    val loadingHistoryChats: Set<String> = emptySet(),
    val qrPayload: String? = null,
    val qrMatrix: QrMatrix? = null,
    val qrExpired: Boolean = false,
    val qrReceivedAtMs: Long = 0L,
    val connectionStatusDetail: String? = null,
    val pairCode: String? = null,
    val passkeyCode: String? = null,
    val startError: String? = null,
    val currentTab: MainTab = MainTab.CHATS,
    val chatFilter: ChatFilter = ChatFilter.ALL,
    val selectedLabelId: String? = null,
    val searchQuery: String = "",
    val ownProfile: OwnProfileState = OwnProfileState(),
    val chats: List<Chat> = emptyList(),
    val messagesByChat: Map<String, List<Message>> = emptyMap(),
    val statuses: List<StatusPost> = emptyList(),
    val channels: List<Channel> = emptyList(),
    val directoryChannels: List<Channel> = emptyList(),
    val directoryLoading: Boolean = false,
    val directoryHasMore: Boolean = false,
    val communities: List<Community> = emptyList(),
    val calls: List<CallLogEntry> = emptyList(),
    val activeCall: ActiveCall? = null,
    val labels: List<ChatLabel> = emptyList(),
    val quickReplies: List<QuickReply> = emptyList(),
    val groupMembers: Map<String, List<GroupMember>> = emptyMap(),
    val groupInviteLinks: Map<String, String> = emptyMap(),
    val groupJoinRequests: Map<String, List<Pair<String, String>>> = emptyMap(),
    val businessProfiles: Map<String, BusinessProfile> = emptyMap(),
    val businessCatalogs: Map<String, List<BusinessProduct>> = emptyMap(),
    val businessCollections: Map<String, List<BusinessCollection>> = emptyMap(),
    val orderDetails: Map<String, OrderDetails> = emptyMap(),
    val ownBusinessProfile: BusinessProfile? = null,
    val businessCategories: List<BusinessCategory> = listOf(
        BusinessCategory("coffee", "Coffee Shop"),
        BusinessCategory("roaster", "Roastery"),
        BusinessCategory("retail", "Shopping & Retail"),
        BusinessCategory("food", "Food & Beverage"),
        BusinessCategory("tech", "Software & Tech"),
        BusinessCategory("education", "Education"),
        BusinessCategory("design", "Design Studio"),
    ),
    val cart: List<CartItem> = emptyList(),
    val orders: List<OrderDetails> = emptyList(),
    val broadcastLists: List<BroadcastList> = emptyList(),
    val recentSearches: List<String> = listOf("GPUI", "coffee", "spec"),
    val groupPermissions: Map<String, GroupPermissions> = emptyMap(),
    val updateState: UpdateCheckState = UpdateCheckState.IDLE,
    val updateProgress: Float = 0f,
    val bugIssues: List<BugIssue> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val toastMessage: String? = null,
    val metaAiOfferedJid: String? = "13135550002@s.whatsapp.net",
) {
    val totalCartCount: Int get() = cart.sumOf { it.quantity }
    val totalUnreadChats: Int
        get() = chats.count { !it.archived && !it.locked && it.kind != ChatKind.CHANNEL && it.unreadCount > 0 }
    val unseenStatusCount: Int
        get() = statuses.count { !it.fromMe && !it.muted && !it.seen }
    val missedCallsCount: Int
        get() = calls.count { it.missed }
    val archivedCount: Int
        get() = chats.count { it.archived && !it.locked && it.kind != ChatKind.CHANNEL }
    val lockedCount: Int
        get() = chats.count { it.locked }
}

val QUICK_REACTIONS = listOf("👍", "❤️", "😂", "😮", "😢", "🙏")
const val MAX_PINNED_CHATS = 3
const val FORWARDED_MANY_TIMES_THRESHOLD = 5
