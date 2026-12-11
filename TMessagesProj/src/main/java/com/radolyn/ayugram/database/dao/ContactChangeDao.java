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
}
