package edu.hitsz.aircraftwar.data.repository;

import java.util.List;

import edu.hitsz.aircraftwar.core.record.GameRecord;
import edu.hitsz.aircraftwar.core.record.GameRecordDao;

/**
 * 记录仓库：界面层只认这一层，不直接碰 DAO 实现。
 *
 * <p>这样换存储（SQLite ↔ 文件）只需要换构造参数；查询/删除的排序与筛选语义也收在这里，
 * Adapter 只负责把 {@link GameRecord} 摆到行布局上。
 *
 * <p>纯 Java，不 import android.*；异步由 ViewModel 的 Executor 负责。
 */
public class RecordRepository {

    /** 排行榜“全部难度”的筛选值；1/2/3 是主菜单三档。 */
    public static final int ALL_DIFFICULTIES = 0;

    /** 面向 core 接口编程；实际可注入 SQLite 或文件实现。 */
    private final GameRecordDao dao;

    public RecordRepository(GameRecordDao dao) {
        // 构造器注入把“选择存储实现”和“调用存储能力”分开。
        this.dao = dao;
    }

    public void add(GameRecord record) {
        // 仓库不重写插入规则，直接把单条实体交给 DAO。
        dao.addRecord(record);
    }

    public void addAll(List<GameRecord> records) {
        // 批量入口保留到 DAO，SQLite 实现可使用一个事务优化。
        dao.addRecords(records);
    }

    /** 记录页：全部记录，按记录时间倒序。 */
    public List<GameRecord> all() {
        // 排序契约由 DAO 实现：记录时间倒序。
        return dao.getAllRecords();
    }

    /** 排行榜：全部或某一开局档位，按分数降序。 */
    public List<GameRecord> ranking(int initialDifficulty) {
        if (initialDifficulty == ALL_DIFFICULTIES) {
            // 0 是“全部”筛选；排序仍由 DAO 的 SQL 做，不在这里二次 sort。
            return dao.getRankingRecords();
        }
        return dao.getRecordsByInitialDifficulty(initialDifficulty);
    }

    public int bestScore(int initialDifficulty) {
        // 结算页只关心某个开局难度的历史最高分。
        return dao.getBestScore(initialDifficulty);
    }

    public void remove(int id) {
        // 用稳定数据库主键删除，不用列表位置或当前排名删除。
        dao.removeRecord(id);
    }

    public void clear() {
        // 清空确认属于 UI 职责；仓库只执行已经确认的操作。
        dao.clearAllRecords();
    }
}
