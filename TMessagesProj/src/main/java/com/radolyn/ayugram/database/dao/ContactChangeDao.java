package com.radolyn.ayugram.database.dao;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;

import com.radolyn.ayugram.database.entities.ContactChange;

import java.util.List;

@Dao
public interface ContactChangeDao {
    @Insert
    void insert(ContactChange change);

    @Query("SELECT * FROM ContactChange WHERE userId = :userId AND peerId = :peerId ORDER BY date DESC, fakeId DESC LIMIT :limit")
    List<ContactChange> getChanges(long userId, long peerId, int limit);

    /** Keep only the newest {@code keep} saved previous photos for a contact (older photo rows stay, without the image). */
    @Query("UPDATE ContactChange SET oldValue = NULL WHERE fakeId IN (SELECT fakeId FROM ContactChange WHERE userId = :userId AND peerId = :peerId AND field = 'photo' AND oldValue IS NOT NULL ORDER BY fakeId DESC LIMIT -1 OFFSET :keep)")
    void trimPhotos(long userId, long peerId, int keep);
}
