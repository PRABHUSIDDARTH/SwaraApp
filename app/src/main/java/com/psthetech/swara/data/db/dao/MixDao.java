package com.psthetech.swara.data.db.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.psthetech.swara.data.db.entity.Mix;

import java.util.List;

@Dao
public interface MixDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsert(Mix mix);

    @Query("SELECT * FROM mixes ORDER BY mixKey ASC")
    LiveData<List<Mix>> allLive();

    @Query("SELECT * FROM mixes WHERE mixKey = :key LIMIT 1")
    LiveData<Mix> byKeyLive(String key);

    /** Blocking query for background thread use */
    @Query("SELECT * FROM mixes ORDER BY mixKey ASC")
    List<Mix> all();

    @Query("SELECT COUNT(*) FROM mixes")
    int count();

    @Query("DELETE FROM mixes")
    void deleteAll();
}
