package com.radolyn.ayugram.database.dao;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;

import com.radolyn.ayugram.database.entities.SpyMessageContentsRead;
import com.radolyn.ayugram.database.entities.SpyMessageRead;

/** Read marks of outgoing messages (Spy "Save Read Date", ported from Nagram XF's SpyDao). */
@Dao
public interface SpyReadDao {
    @Insert
    void insert(SpyMessageRead read);

    @Insert
    void insert(SpyMessageContentsRead contentsRead);

    @Query("SELECT * FROM SpyMessageRead WHERE userId = :userId AND dialogId = :dialogId AND messageId = :messageId LIMIT 1")
    SpyMessageRead getMessageRead(long userId, long dialogId, int messageId);

    @Query("SELECT * FROM SpyMessageContentsRead WHERE userId = :userId AND dialogId = :dialogId AND messageId = :messageId LIMIT 1")
    SpyMessageContentsRead getMessageContentsRead(long userId, long dialogId, int messageId);

    @Query("DELETE FROM SpyMessageRead WHERE userId = :userId AND dialogId = :dialogId")
    void deleteForDialog(long userId, long dialogId);

    @Query("DELETE FROM SpyMessageContentsRead WHERE userId = :userId AND dialogId = :dialogId")
    void deleteContentsForDialog(long userId, long dialogId);

    @Query("SELECT COUNT(*) FROM SpyMessageRead")
    int getReadCount();

    @Query("SELECT COUNT(*) FROM SpyMessageContentsRead")
    int getContentsReadCount();
}
