package home.quiet.mobile.data;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;
import java.util.List;

@Dao
public interface AssistantDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) void saveItem(SavedItem item);
    @Transaction default void saveAgentCheckpoint(SavedItem current, SavedItem history) {
        saveItem(history);
        saveItem(current);
    }
    @Transaction default void savePerformanceReport(SavedItem report, SavedItem current) {
        saveItem(report);
        saveItem(current);
    }
    @Transaction default void saveAdObservation(SavedItem item, String key, int user, long expectedChange) {
        if (latestAdChange(key, user) != expectedChange) throw new IllegalStateException("配置已有变化，请重新确认后记录。原观察保留");
        saveItem(item);
    }
    @Query("SELECT * FROM saved_items WHERE kind=:kind ORDER BY updatedAt DESC LIMIT 100") List<SavedItem> items(String kind);
    @Query("SELECT * FROM saved_items WHERE kind='APP_CHANGE' ORDER BY `key`") List<SavedItem> allAppChanges();
    @Query("SELECT * FROM saved_items WHERE `key`=:key LIMIT 1") SavedItem item(String key);
    @Insert long insertTask(TaskEntry task);
    @Query("SELECT * FROM tasks WHERE id=:id LIMIT 1") TaskEntry task(long id);
    @Query("UPDATE tasks SET state='WAITING_USER', detail='已交给安卓安装器，重新打开后读实际版本', updatedAt=:now WHERE id=:id AND state='RUNNING' AND sent=1")
    void awaitInstaller(long id, long now);
    @Query("UPDATE tasks SET state=:state, detail=:detail, sent=:sent, deviceKey=:deviceKey, updatedAt=:now WHERE id=:id")
    void updateTask(long id, String state, String detail, boolean sent, String deviceKey, long now);
    @Query("UPDATE tasks SET target=:target, baseline=:baseline, expected=:expected, androidUser=:user, state='RUNNING', sent=1, detail='单项计划已保存，发送后中断需核对', updatedAt=:now WHERE id=:id AND sent=0")
    int prepareSend(long id, String target, String baseline, String expected, int user, long now);
    @Query("UPDATE tasks SET deviceKey=:deviceKey, androidUser=:user WHERE id=:id")
    void identifyTask(long id, String deviceKey, int user);
    @Query("SELECT * FROM tasks ORDER BY id DESC") List<TaskEntry> tasks();
    @Query("SELECT COALESCE(MAX(id),0) FROM tasks WHERE deviceKey=:key AND androidUser=:user AND writeOperation=1 AND sent=1")
    long latestSentWrite(String key, int user);
    @Query("SELECT COALESCE(MAX(id),0) FROM tasks WHERE deviceKey=:key AND androidUser=:user AND writeOperation=1 AND sent=1 AND kind IN ('INSTALL_APK','CONFIGURE_HOME','RESTORE_HOME','TAKEOVER_HOME','RESTORE_TAKEOVER','PACKAGE_ACTION','APPLY_PERSONAL')")
    long latestAdChange(String key, int user);
    @Query("SELECT * FROM tasks WHERE deviceKey=:deviceKey AND androidUser=:user AND sent=1 AND writeOperation=1 AND kind IN ('INSTALL_APK','CONFIGURE_HOME','RESTORE_HOME','TAKEOVER_HOME','RESTORE_TAKEOVER','OPEN_QUIETTV') AND state IN ('UNKNOWN','SENT','READING','PREPARING','RUNNING') ORDER BY id DESC")
    List<TaskEntry> pendingDesktopWrites(String deviceKey, int user);
    @Query("SELECT * FROM devices ORDER BY readAt DESC") List<DeviceEntry> devices();
    @Query("SELECT * FROM devices WHERE identityKey=:key LIMIT 1") DeviceEntry device(String key);
    @Query("DELETE FROM devices WHERE identityKey=:key") void forgetDevice(String key);
    @Insert(onConflict = OnConflictStrategy.REPLACE) void saveDevice(DeviceEntry device);
    @Query("UPDATE tasks SET state = CASE WHEN writeOperation AND sent THEN 'UNKNOWN' ELSE 'INTERRUPTED' END, detail='上次任务已中断，重新连接后核对', updatedAt=:now WHERE state IN ('PREPARING','CONNECTING','AUTHORIZING','READING','RUNNING')")
    void recoverInterrupted(long now);
}
