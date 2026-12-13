package com.liskovsoft.youtubeapi.channelgroups

import android.net.Uri
import com.liskovsoft.googleapi.youtubedata3.YouTubeDataServiceInt
import com.liskovsoft.mediaserviceinterfaces.ChannelGroupService
import com.liskovsoft.mediaserviceinterfaces.data.ItemGroup
import com.liskovsoft.mediaserviceinterfaces.data.ItemGroup.Item
import com.liskovsoft.sharedutils.helpers.Helpers
import com.liskovsoft.sharedutils.rx.RxHelper
import com.liskovsoft.youtubeapi.channelgroups.importing.grayjay.GrayJayService
import com.liskovsoft.youtubeapi.channelgroups.importing.newpipe.NewPipeService
import com.liskovsoft.youtubeapi.channelgroups.importing.pockettube.PocketTubeService
import com.liskovsoft.youtubeapi.channelgroups.models.ItemGroupImpl
import com.liskovsoft.youtubeapi.channelgroups.models.ItemImpl
import com.liskovsoft.youtubeapi.service.internal.MediaServicePrefs
import io.reactivex.Observable
import com.liskovsoft.youtubeapi.service.internal.MelloProfiles
import java.io.File

internal object ChannelGroupServiceImpl: MediaServicePrefs.ProfileChangeListener,
    ChannelGroupService {
    private const val SUBSCRIPTIONS_GROUP_ID: String = "1000"
    private const val SUBSCRIPTIONS_GROUP_NAME: String = "Subscriptions"
    private const val NOTIFICATIONS_GROUP_ID: String = "1001"
    private const val NOTIFICATIONS_GROUP_NAME: String = "Notifications"
    private const val CHANNEL_GROUP_DATA = "channel_group_data"
    private val mImportServices = listOf(PocketTubeService, GrayJayService, NewPipeService)
    private var mChannelGroups: MutableList<ItemGroup> = mutableListOf()
    @Volatile private var owner: Any? = null

    var cachedChannel: Item? = null
        @Synchronized get() = field.takeIf { active() }
        @Synchronized set(value) {
            field = value?.takeIf { active() && it is ItemImpl && it.profileSession === owner }
        }

    private fun active() = MelloProfiles.isCurrent(owner)
    private fun eligible(group: ItemGroup?): Boolean = active() && group is ItemGroupImpl &&
        group.profileSession === owner && group.getItems().all { it is ItemImpl && it.profileSession === owner }

    init {
        MediaServicePrefs.addListener(this)
        restoreData()
    }

    override fun onProfileChanged() {
        restoreData()
    }

    @Synchronized
    override fun getChannelGroups(): List<ItemGroup> {
        if (!active()) return emptyList()
        return mChannelGroups.filter { it.id != SUBSCRIPTIONS_GROUP_ID && it.id != NOTIFICATIONS_GROUP_ID }
    }

    @Synchronized
    override fun addChannelGroup(group: ItemGroup) {
        if (!eligible(group)) return
        // Move to the top
        mChannelGroups.remove(group)
        mChannelGroups.add(0, group)
        persistData()
    }

    @Synchronized
    override fun removeChannelGroup(group: ItemGroup?) {
        if (!eligible(group) || mChannelGroups.none { it === group }) return
        if (mChannelGroups.contains(group)) {
            mChannelGroups.remove(group)
            persistData()
        }
    }

    @Synchronized
    override fun findChannelGroupById(channelGroupId: String?): ItemGroup? {
        if (!active()) return null
        if (channelGroupId == null) {
            return null
        }

        for (group in mChannelGroups) {
            if (group.id == channelGroupId) {
                return group
            }
        }

        return null
    }

    @Synchronized
    override fun findChannelGroupByTitle(title: String): ItemGroup? {
        if (!active()) return null
        for (group in mChannelGroups) {
            if (group.title == title) {
                return group
            }
        }

        return null
    }

    //fun backupSubscribedChannels(subscribedChannels: MediaGroup) {
    //    val items = subscribedChannels.mediaItems?.map {
    //        ItemImpl(it.channelId, it.title, it.cardImageUrl, it.videoId, it.secondTitle)
    //    } ?: return
    //    val group = ItemGroupImpl(SUBSCRIPTION_GROUP_ID, SUBSCRIPTION_GROUP_NAME, null, items.toMutableList())
    //    addChannelGroup(group)
    //}

    fun getSubscribedChannelGroup(): ItemGroup {
        return findOrInitGroup(SUBSCRIPTIONS_GROUP_ID, SUBSCRIPTIONS_GROUP_NAME)
    }

    fun getSubscribedChannelIds(): Array<String>? {
        return findChannelIdsForGroup(SUBSCRIPTIONS_GROUP_ID)
    }

    fun getNotificationChannelGroup(): ItemGroup {
        return findOrInitGroup(NOTIFICATIONS_GROUP_ID, NOTIFICATIONS_GROUP_NAME)
    }

    fun getNotificationChannelIds(): Array<String>? {
        return findChannelIdsForGroup(NOTIFICATIONS_GROUP_ID)
    }

    @Synchronized
    override fun findChannelIdsForGroup(channelGroupId: String?): Array<String>? {
        if (!active()) return null
        if (channelGroupId == null) {
            return null
        }

        val result: MutableList<String> = ArrayList()

        var itemGroup: ItemGroup? = null

        for (group in mChannelGroups) {
            if (group.id == channelGroupId) {
                itemGroup = group
                break
            }
        }

        itemGroup?.let {
            for (channel in it.items) {
                channel.channelId?.let { result.add(it) }
            }
        }

        return result.toTypedArray().ifEmpty { null }
    }

    @Synchronized
    override fun isEmpty(): Boolean {
        if (!active()) return true
        return mChannelGroups.isEmpty()
    }

    override fun importGroupsObserve(uri: Uri): Observable<List<ItemGroup>> {
        val origin = owner
        return RxHelper.fromCallable<List<ItemGroup>> {
            if (!MelloProfiles.isCurrent(origin)) return@fromCallable emptyList()
            importGroupsReal(uri, origin) ?: throw IllegalArgumentException("Unreadable channel group import")
        }.filter { MelloProfiles.isCurrent(origin) }
    }

    override fun importGroupsObserve(file: File): Observable<List<ItemGroup>> {
        val origin = owner
        return RxHelper.fromCallable<List<ItemGroup>> {
            if (!MelloProfiles.isCurrent(origin)) return@fromCallable emptyList()
            importGroupsReal(file, origin) ?: throw IllegalArgumentException("Unreadable channel group import")
        }.filter { MelloProfiles.isCurrent(origin) }
    }

    override fun createChannelGroup(title: String, iconUrl: String?, items: List<Item>): ItemGroup {
        return ItemGroupImpl(title = title, iconUrl = iconUrl, items = items.toMutableList())
    }

    @Synchronized
    override fun renameChannelGroup(itemGroup: ItemGroup, title: String) {
        if (!eligible(itemGroup) || mChannelGroups.none { it === itemGroup }) return
        addChannelGroup(ItemGroupImpl(itemGroup.id, title, itemGroup.iconUrl, itemGroup.items.toMutableList()))
    }

    override fun createChannel(channelId: String, title: String?, iconUrl: String?): Item {
        return ItemImpl(channelId = channelId, title = title, iconUrl = iconUrl)
    }

    private fun importGroupsReal(uri: Uri, origin: Any?): List<ItemGroup>? {
        val groups = mImportServices.firstNotNullOfOrNull { it.importGroups(uri) } ?: return null
        return persistGroups(groups, origin)
    }

    private fun importGroupsReal(file: File, origin: Any?): List<ItemGroup>? {
        val groups = mImportServices.firstNotNullOfOrNull {
            val result = it.importGroups(file)
            if (it is NewPipeService && result != null) {
                // NewPipe can export only subscribed channels
                result.firstOrNull()?.items?.let {
                    synchronized(this) {
                        if (origin === owner && active()) getSubscribedChannelGroup().addAll(it)
                    }
                }
                emptyList()
            } else
                result
        } ?: return null
        return persistGroups(groups, origin)
    }

    @Synchronized
    private fun persistGroups(groups: List<ItemGroup>, origin: Any?): List<ItemGroup> {
        if (owner !== origin || !active() || !groups.all(::eligible)) return emptyList()
        val result = mutableListOf<ItemGroup>()

        groups.forEach {
            //val idx = mChannelGroups?.indexOf(it) ?: -1
            val contains = Helpers.containsIf(mChannelGroups) { item -> item.title == it.title }
            if (contains) { // already exists
                //mChannelGroups?.add(ChannelGroupImpl(title = "${it.title} 2", iconUrl = it.iconUrl, channels = it.channels))
                return@forEach
            }

            mChannelGroups.add(it)
            result.add(it)
        }

        if (result.isNotEmpty()) {
            persistData()
        }

        return result
    }

    override fun exportData(data: String?) {
        // Legacy bulk strings carry no owner. Only explicit scoped file import may add groups.
    }

    @JvmStatic
    fun subscribe(subscribe: Boolean, channelId: String, title: String?, iconUrl: String?) {
        val origin = owner
        if (!MelloProfiles.isCurrent(origin)) return
        val group: ItemGroup = getSubscribedChannelGroup()

        if (subscribe) {
            val realCachedChannel = cachedChannel
            val newChannel = if (channelId == realCachedChannel?.channelId)
                realCachedChannel
            else if (title == null || iconUrl == null) {
                val channelMetadata = YouTubeDataServiceInt.getChannelMetadata(channelId)
                val metadata = channelMetadata?.firstOrNull()
                ItemImpl(channelId, metadata?.title ?: title, metadata?.cardImageUrl ?: iconUrl)
            } else
                ItemImpl(channelId, title, iconUrl)
            synchronized(this) {
                if (owner === origin && eligible(group)) group.add(newChannel)
            }
        } else {
            synchronized(this) {
                if (owner === origin && eligible(group)) group.remove(channelId)
            }
        }
    }

    fun isSubscribed(channelId: String): Boolean {
        val group: ItemGroup? = findChannelGroupById(SUBSCRIPTIONS_GROUP_ID)

        return group?.contains(channelId) ?: false
    }

    @Synchronized
    private fun restoreData() {
        cachedChannel = null
        mChannelGroups = mutableListOf()
        owner = MelloProfiles.current()
        if (!active()) return
        val split = Helpers.splitData(MediaServicePrefs.getProfileData(owner, CHANNEL_GROUP_DATA))
        val groups: MutableList<ItemGroup> = Helpers.parseList(split, 0, ItemGroupImpl::fromString)
        if (active() && groups.all(::eligible)) mChannelGroups = groups
    }

    @Synchronized
    fun persistGroup(group: ItemGroup) {
        if (eligible(group) && mChannelGroups.any { it === group }) persistData()
    }

    @Synchronized
    fun persistData() {
        // Serialize the originating snapshot now. MelloProfiles handles coalesced disk I/O.
        if (!active() || !mChannelGroups.all(::eligible)) return
        MediaServicePrefs.setProfileData(owner, CHANNEL_GROUP_DATA, Helpers.mergeData(mChannelGroups))
    }

    @Synchronized
    private fun findOrInitGroup(id: String, title: String): ItemGroup {
        return findChannelGroupById(id) ?: initGroup(id, title)
    }

    private fun initGroup(id: String, title: String): ItemGroup {
        val group = ItemGroupImpl(id, title, null, mutableListOf())
        addChannelGroup(group)

        return group
    }
}