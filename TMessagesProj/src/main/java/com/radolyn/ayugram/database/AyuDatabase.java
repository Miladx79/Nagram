/*
 * This is the source code of AyuGram for Android.
 *
 * We do not and cannot prevent the use of our code,
 * but be respectful and credit the original author.
 *
 * Copyright @Radolyn, 2023
 */

package com.radolyn.ayugram.database;

import com.radolyn.ayugram.database.dao.SpyReadDao;
import com.radolyn.ayugram.database.entities.SpyMessageContentsRead;
import com.radolyn.ayugram.database.entities.SpyMessageRead;

import androidx.room.Database;

import com.radolyn.ayugram.database.dao.RegexFilterDao;
import com.radolyn.ayugram.database.entities.RegexFilter;
import com.radolyn.ayugram.database.entities.RegexFilterGlobalExclusion;
import androidx.room.RoomDatabase;

import com.radolyn.ayugram.database.dao.DeletedDialogDao;
import com.radolyn.ayugram.database.dao.DeletedMessageDao;
import com.radolyn.ayugram.database.dao.EditedMessageDao;
import com.radolyn.ayugram.database.dao.LastSeenDao;
import com.radolyn.ayugram.database.entities.DeletedDialog;
import com.radolyn.ayugram.database.entities.DeletedMessage;
import com.radolyn.ayugram.database.entities.DeletedMessageReaction;
import com.radolyn.ayugram.database.entities.EditedMessage;
import com.radolyn.ayugram.database.entities.LastSeenEntity;

@Database(entities = {
        EditedMessage.class,
        DeletedMessage.class,
        DeletedMessageReaction.class,
        LastSeenEntity.class,
        DeletedDialog.class,
        SpyMessageRead.class,
        SpyMessageContentsRead.class,
        RegexFilter.class,
        RegexFilterGlobalExclusion.class,
        com.radolyn.ayugram.database.entities.ContactChange.class
}, version = AyuDatabase.VERSION)
public abstract class AyuDatabase extends RoomDatabase {
    public static final int MIN_SUPPORTED_VERSION = 21;
    public static final int VERSION = 31;
    /** Last version whose schema is shared with upstream NagramX/AyuGram builds (safe to replace with). */
    public static final int MAX_SHARED_VERSION = 26;

    public abstract EditedMessageDao editedMessageDao();

    public abstract DeletedMessageDao deletedMessageDao();

    public abstract LastSeenDao lastSeenDao();

    public abstract DeletedDialogDao deletedDialogDao();

    public abstract SpyReadDao spyReadDao();

    public abstract RegexFilterDao regexFilterDao();

    public abstract com.radolyn.ayugram.database.dao.ContactChangeDao contactChangeDao();
}
