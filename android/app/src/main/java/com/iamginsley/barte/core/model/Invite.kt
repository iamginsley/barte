package com.iamginsley.barte.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant
import java.util.UUID

/** What someone sees before joining with a code. */
@Serializable
data class InvitePreview(
    @SerialName("group_id") @Serializable(UuidSerializer::class) val groupId: UUID,
    val name: String,
    val currency: String,
    val color: Int,
    @SerialName("is_member") val isMember: Boolean,
    val members: List<Person>,
) {
    @Serializable
    data class Person(
        @Serializable(UuidSerializer::class) val id: UUID,
        val name: String,
        @SerialName("is_claimed") val isClaimed: Boolean,
    )

    /** A card for the preview, without expenses. */
    val card: SplitGroup
        get() = SplitGroup(
            id = groupId, name = name, currency = currency, color = CardColor.of(color), createdAt = Instant.EPOCH,
            members = members.map { Member(it.id, it.name) }, expenses = emptyList(),
        )
}
