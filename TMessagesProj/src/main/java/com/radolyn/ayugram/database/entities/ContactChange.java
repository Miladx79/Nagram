package com.radolyn.ayugram.database.entities;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * One saved change of a user's name, username, bio or photo (FE005 "save user info",
 * table inu_contact_changes). {@code userId} is the account that saw the change, {@code peerId} the changed user.
 */
@Entity(indices = {@Index(value = {"userId", "peerId", "date"})})
public class ContactChange {
    @PrimaryKey(autoGenerate = true)
    public long fakeId;
    public long userId;
    public long peerId;
    @NonNull
    public String field = "";
    public String oldValue;
    public String newValue;
    public int date;
}
