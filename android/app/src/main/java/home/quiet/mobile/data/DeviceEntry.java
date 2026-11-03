package home.quiet.mobile.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "devices")
public class DeviceEntry {
    @PrimaryKey @NonNull public String identityKey = "";
    @NonNull public String manufacturer = "";
    @NonNull public String model = "";
    @NonNull public String api = "";
    @NonNull public String release = "";
    @NonNull public String abi = "";
    @NonNull public String androidUser = "";
    @NonNull public String host = "";
    public int port;
    public long readAt;
}
