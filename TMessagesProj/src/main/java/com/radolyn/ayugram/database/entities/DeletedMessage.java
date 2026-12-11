/*
 * This is the source code of AyuGram for Android.
 *
 * We do not and cannot prevent the use of our code,
 * but be respectful and credit the original author.
 *
 * Copyright @Radolyn, 2023
 */

package com.radolyn.ayugram.database.entities;

import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(
        indices = {
                @Index(value = {"userId", "dialogId", "messageId"}),
                @Index(value = {"userId", "dialogId", "topicId", "messageId"}),
                @Index(value = {"userId", "dialogId", "replyMessageId", "messageId"}),
                @Index(value = {"userId", "dialogId", "groupedId", "messageId"}),
                @Index(value = {"dialogId"})
        }
)
public class DeletedMessage extends AyuMessageBase {
    /** {@link #ayuFlags}: saved from the notification (push row) of a message that never reached the chat. */
    public static final int AYU_FLAG_RESCUED = 1;

    @PrimaryKey(autoGenerate = true)
    public long fakeId;

    /** Nagram (schema 30): bit flags, see AYU_FLAG_*. */
    @ColumnInfo(defaultValue = "0")
    public int ayuFlags;
}
