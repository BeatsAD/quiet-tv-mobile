package home.quiet.mobile.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "tasks")
public class TaskEntry {
    @PrimaryKey(autoGenerate = true) public long id;
    @NonNull public String kind = "READ_DEVICE";
    @NonNull public String title = "连接并核对电视";
    @NonNull public String state = "PREPARING";
    @NonNull public String detail = "";
    @NonNull public String deviceKey = "";
    public boolean writeOperation = false;
    public boolean sent = false;
    public long createdAt;
    public long updatedAt;
}
