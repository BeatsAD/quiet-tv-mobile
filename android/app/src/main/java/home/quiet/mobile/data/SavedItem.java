package home.quiet.mobile.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

/** Versioned domain documents. Credentials and APK bytes are never stored here. */
@Entity(tableName = "saved_items")
public class SavedItem {
    @PrimaryKey @NonNull public String key = "";
    @NonNull public String kind = "";
    @NonNull public String json = "{}";
    public long updatedAt;
}
