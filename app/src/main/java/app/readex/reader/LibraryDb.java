package app.readex.reader;

import androidx.annotation.NonNull;
import androidx.room.*;
import java.util.List;

@Database(entities = {LibraryDb.Entry.class}, version = 1, exportSchema = false)
public abstract class LibraryDb extends RoomDatabase {
    public abstract Records records();

    @Entity(tableName = "library_data", primaryKeys = {"owner", "name"})
    public static class Entry {
        @NonNull public String owner;
        @NonNull public String name;
        @NonNull public String value;

        public Entry(@NonNull String owner, @NonNull String name, @NonNull String value) {
            this.owner = owner;
            this.name = name;
            this.value = value;
        }
    }

    @Dao
    public interface Records {
        @Query("SELECT value FROM library_data WHERE owner=:owner AND name=:name")
        String get(String owner, String name);

        @Insert(onConflict = OnConflictStrategy.REPLACE)
        void put(Entry entry);

        @Query("SELECT * FROM library_data WHERE owner=:owner AND name LIKE 'pending:%' ORDER BY name")
        List<Entry> pending(String owner);

        @Query("DELETE FROM library_data WHERE owner=:owner AND name=:name AND value=:value")
        void acknowledge(String owner, String name, String value);
    }
}
