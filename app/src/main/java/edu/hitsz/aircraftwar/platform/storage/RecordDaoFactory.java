package edu.hitsz.aircraftwar.platform.storage;

import android.content.Context;

import edu.hitsz.aircraftwar.core.record.GameRecordDao;

/**
 * 选择 {@link GameRecordDao} 的实现：正式用 SQLite，文件实现作对照。
 *
 * <p>课件 p14 的原话是“文件存储与数据库存储对外提供同一套 DAO 接口，只需替换实现类，
 * Activity 与 Adapter 无需改动”。本工程把这个开关收在这一行：把 {@link #USE_FILE_STORE}
 * 改成 {@code true}，界面层一行都不用动（数据当然会换成另一个文件里的）。
 */
public final class RecordDaoFactory {

    /** 对照实现开关；正式构建保持 false。 */
    private static final boolean USE_FILE_STORE = false;

    private RecordDaoFactory() {
        // 工具类不允许实例化，所有选择逻辑通过静态 create 入口完成。
    }

    public static GameRecordDao create(Context context) {
        // FilesDir 与 SQLiteOpenHelper 都不需要页面 Context；转为 applicationContext 避免泄漏 Activity。
        Context appContext = context.getApplicationContext();
        if (USE_FILE_STORE) {
            // 文件实现把序列化文件放在应用 filesDir，同样不需要存储权限。
            return new FileRecordDao(appContext.getFilesDir());
        }
        // 正式分支返回手写 SQLiteOpenHelper/DAO 实现。
        return new SqliteRecordDao(appContext);
    }
}
