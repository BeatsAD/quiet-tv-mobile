package home.quiet.mobile.data;

import androidx.room.Database;
import androidx.room.RoomDatabase;

@Database(entities = {TaskEntry.class, DeviceEntry.class}, version = 1, exportSchema = true)
public abstract class AssistantDatabase extends RoomDatabase {
    public abstract AssistantDao assistantDao();
}
