package edu.hitsz.aircraftwar.platform.storage;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.util.ArrayList;
import java.util.List;

import edu.hitsz.aircraftwar.core.record.GameRecord;
import edu.hitsz.aircraftwar.core.record.GameRecordDao;

/**
 * {@link GameRecordDao} 的 SQLite 实现（{@code 实验4.pdf} p14–p16 的正式存储）。
 *
 * <p>与老师 {@code SQLiteDemo} 的区别（答辩时可直接对照）：
 * <ul>
 *   <li>查询用 {@code whereArgs} 占位，不把参数拼进 SQL；</li>
 *   <li>Cursor 放在 try-with-resources 里，异常路径也会关闭；</li>
 *   <li>批量写入包在一个事务里，1000 条不会逐条提交；</li>
 *   <li>不静态持有 Activity，{@link RecordDbHelper} 只拿 applicationContext。</li>
 * </ul>
 *
 * <p>线程约定：本类不做异步，调用方（ViewModel 的 Executor）负责不在主线程调用。
 *
 * <p>本工程不提供“修改成绩”的入口，因此 DAO 契约只有增/查/删；课件 p16 的
 * {@code update} 是通用 API，这里不为凑 CRUD 加一个用不到的写接口——答辩时说明这个取舍。
 */
public class SqliteRecordDao implements GameRecordDao {

    /** 统一管理数据库文件创建、版本升级和连接复用。 */
    private final RecordDbHelper helper;

    public SqliteRecordDao(Context context) {
        // 正式入口取得进程级 Helper 单例，再委托给可注入构造器。
        this(RecordDbHelper.getInstance(context));
    }

    /** 测试可注入独立库；正式代码走上面的 Context 入口。 */
    public SqliteRecordDao(RecordDbHelper helper) {
        // 测试可以传入指向独立数据库文件的 Helper。
        this.helper = helper;
    }

    @Override
    public void addRecord(GameRecord record) {
        // ContentValues 是 Android 对“一行键值”的封装（课件 p16 的 insert 参数）；
        // insertOrThrow 失败直接抛异常，不把 -1 悄悄带给上层。
        // 首次调用可能触发建库和 onCreate；后续复用已打开的连接。
        SQLiteDatabase db = helper.getWritableDatabase();
        // insertOrThrow 返回 SQLite 生成的 rowid；回写实体后 Adapter 才能拿到稳定 _id。
        long id = db.insertOrThrow(RecordDbHelper.TABLE, null, toValues(record));
        // 数据库 rowid 在本项目规模内可安全转 int，并成为 GameRecord 的主键。
        record.setId((int) id);
    }

    @Override
    public void addRecords(List<GameRecord> records) {
        // 课件 p16 的事务：beginTransaction → setTransactionSuccessful → endTransaction。
        // 1000 条测试数据必须一次提交，否则每条一次 fsync 会明显慢。
        if (records == null || records.isEmpty()) {
            // 空批次不必打开数据库或创建事务。
            return;
        }
        SQLiteDatabase db = helper.getWritableDatabase();
        // SQLite 事务默认排他地保护这一批写入：要么全部提交，要么异常时全部回滚。
        db.beginTransaction();
        try {
            for (GameRecord record : records) {
                // 每条记录复用单条插入的字段映射，但共享同一个事务提交点。
                long id = db.insertOrThrow(RecordDbHelper.TABLE, null, toValues(record));
                record.setId((int) id);
            }
            // 只做“成功标记”，真正提交发生在 finally 的 endTransaction。
            db.setTransactionSuccessful();
        } finally {
            // 无论成功或异常都必须结束事务；未标记成功时 SQLite 自动回滚。
            db.endTransaction();
        }
    }

    @Override
    public void removeRecord(int id) {
        // whereArgs 占位，不把 id 拼进 SQL；与老师 demo 的字符串拼接形成对照。
        SQLiteDatabase db = helper.getWritableDatabase();
        // delete 返回受影响行数；当前 UI 不需要展示“已删几条”，因此无需向上返回。
        db.delete(RecordDbHelper.TABLE, RecordDbHelper.COL_ID + "=?",
                new String[]{String.valueOf(id)});
    }

    @Override
    public List<GameRecord> getAllRecords() {
        // 记录页：全部流水按“最近打的在前”；排行榜用下面的 getRankingRecords。
        return query(null, null, RecordDbHelper.COL_RECORD_TIME + " DESC, "
                + RecordDbHelper.COL_ID + " DESC");
    }

    @Override
    public List<GameRecord> getRecordsByInitialDifficulty(int initialDifficulty) {
        // 课件 p16 的 orderBy：score DESC 直接得到排行榜顺序；同分用 recordTime/id
        // 做稳定 tie-breaker，避免刷新时同分行来回跳。
        return query(RecordDbHelper.COL_INITIAL_DIFFICULTY + "=?",
                new String[]{String.valueOf(initialDifficulty)},
                RecordDbHelper.COL_SCORE + " DESC, "
                        + RecordDbHelper.COL_RECORD_TIME + " ASC, "
                        + RecordDbHelper.COL_ID + " ASC");
    }

    @Override
    public List<GameRecord> getRankingRecords() {
        // “全部难度”排行榜：不筛选，仍按分数降序；难度列由行内文案展示。
        return query(null, null, RecordDbHelper.COL_SCORE + " DESC, "
                + RecordDbHelper.COL_RECORD_TIME + " ASC, "
                + RecordDbHelper.COL_ID + " ASC");
    }

    @Override
    public int getBestScore(int initialDifficulty) {
        // 用 SQL 的 MAX 聚合，不把整表读进内存再取最大值（对比文件实现的循环）。
        SQLiteDatabase db = helper.getReadableDatabase();
        String sql = "SELECT MAX(" + RecordDbHelper.COL_SCORE + ") FROM " + RecordDbHelper.TABLE
                + " WHERE " + RecordDbHelper.COL_INITIAL_DIFFICULTY + "=?";
        try (Cursor cursor = db.rawQuery(sql, new String[]{String.valueOf(initialDifficulty)})) {
            if (cursor.moveToFirst() && !cursor.isNull(0)) {
                return cursor.getInt(0);
            }
            return 0;
        }
    }

    @Override
    public void clearAllRecords() {
        // null selection 表示删除表内全部行，但保留表结构和索引。
        SQLiteDatabase db = helper.getWritableDatabase();
        db.delete(RecordDbHelper.TABLE, null, null);
    }

    private List<GameRecord> query(String selection, String[] selectionArgs, String orderBy) {
        SQLiteDatabase db = helper.getReadableDatabase();
        // 查询结果先映射为纯 Java 对象，Cursor 不越过 DAO 边界。
        List<GameRecord> records = new ArrayList<>();
        // try-with-resources 保证异常路径也 close()；对比老师 demo 的 cursor.close() 只在正常路径。
        // columns=null 表示读取全列；selectionArgs 会由 SQLite 绑定到 ?，不会作为 SQL 文本执行。
        try (Cursor cursor = db.query(RecordDbHelper.TABLE, null, selection, selectionArgs,
                null, null, orderBy)) {
            // Cursor 初始位置在第一行之前；moveToNext 同时完成首行定位与后续遍历。
            while (cursor.moveToNext()) {
                // 当前游标行转成独立实体后加入结果列表。
                records.add(fromCursor(cursor));
            }
        }
        // Cursor 已由 try-with-resources 关闭，调用方只拿普通 List。
        return records;
    }

    private static ContentValues toValues(GameRecord record) {// 因为SQLite插入需要ContentValues
        // ContentValues 的键必须与建表列名一致；值类型决定 SQLite 绑定类型。
        ContentValues values = new ContentValues();
        // name 列声明 NOT NULL，因此 Java null 统一归一为空字符串。
        values.put(RecordDbHelper.COL_NAME, record.getName() == null ? "" : record.getName());
        // 以下逐项把领域对象字段映射到一行数据库值。
        values.put(RecordDbHelper.COL_SCORE, record.getScore());
        values.put(RecordDbHelper.COL_ENEMIES_KILLED, record.getEnemiesKilled());
        values.put(RecordDbHelper.COL_GAME_TIME, record.getGameTime());
        values.put(RecordDbHelper.COL_RECORD_TIME, record.getRecordTime());
        values.put(RecordDbHelper.COL_DIFFICULTY, record.getDifficulty());
        values.put(RecordDbHelper.COL_INITIAL_DIFFICULTY, record.getInitialDifficulty());
        // synced 用建表默认值 0；S4 上传成功后由同步层更新，不在本阶段写。
        return values;
    }

    private static GameRecord fromCursor(Cursor cursor) {
        // 每一行创建一个新领域对象，避免多个列表项共享可变实例。
        GameRecord record = new GameRecord();
        // getColumnIndexOrThrow 在 schema 与代码不一致时立即报出列名，而不是读取错误下标。
        record.setId(cursor.getInt(cursor.getColumnIndexOrThrow(RecordDbHelper.COL_ID)));
        record.setName(cursor.getString(cursor.getColumnIndexOrThrow(RecordDbHelper.COL_NAME)));
        record.setScore(cursor.getInt(cursor.getColumnIndexOrThrow(RecordDbHelper.COL_SCORE)));
        record.setEnemiesKilled(cursor.getInt(
                cursor.getColumnIndexOrThrow(RecordDbHelper.COL_ENEMIES_KILLED)));
        record.setGameTime(cursor.getLong(
                cursor.getColumnIndexOrThrow(RecordDbHelper.COL_GAME_TIME)));
        record.setRecordTime(cursor.getLong(
                cursor.getColumnIndexOrThrow(RecordDbHelper.COL_RECORD_TIME)));
        record.setDifficulty(cursor.getInt(
                cursor.getColumnIndexOrThrow(RecordDbHelper.COL_DIFFICULTY)));
        record.setInitialDifficulty(cursor.getInt(
                cursor.getColumnIndexOrThrow(RecordDbHelper.COL_INITIAL_DIFFICULTY)));
        // synced 是 S4 平台同步字段，当前 GameRecord 不承载它，所以这里不读取。
        return record;
    }
}
