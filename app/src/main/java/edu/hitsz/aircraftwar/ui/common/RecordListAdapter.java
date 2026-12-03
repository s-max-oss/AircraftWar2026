package edu.hitsz.aircraftwar.ui.common;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import edu.hitsz.aircraftwar.R;
import edu.hitsz.aircraftwar.core.record.GameRecord;

/**
 * 排行榜/记录页共用的 BaseAdapter（课件 p8–p9 的 4 个必写方法与 getView 复用）。
 *
 * <p>排行榜模式：名次=当前位置+1，第一行高亮；记录模式：名次仍是序号，但不做高亮，
 * 副信息多显示终局等级与记录时间。两种模式共用行布局，区别只在绑定文案。
 *
 * <p>删除按钮的点击在 Adapter 内部绑定（课件 p7：BaseAdapter 能在内部给控件绑事件），
 * 通过 {@link OnDeleteListener} 把“删哪条”交回页面，Adapter 不碰数据库。
 */
public class RecordListAdapter extends BaseAdapter {

    public interface OnDeleteListener {
        /** Adapter 只报告被点击的实体，删除策略由 Fragment/ViewModel 决定。 */
        void onDelete(GameRecord record);
    }

    /** 把 item_record.xml 实例化为一行 View。 */
    private final LayoutInflater inflater;
    /** 获取颜色、字符串和难度文案所需的上下文。 */
    private final Context context;
    /** true=排行榜展示；false=全部记录流水展示。 */
    private final boolean rankingMode;
    /** 删除按钮向页面回传事件的接口。 */
    private final OnDeleteListener deleteListener;
    /** 复用日期格式器，避免每次绑定记录行都重新创建。 */
    private final SimpleDateFormat dateFormat =
            new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault());

    private List<GameRecord> items = Collections.emptyList();

    public RecordListAdapter(Context context, boolean rankingMode, OnDeleteListener deleteListener) {
        // 保存页面配置；Adapter 生命周期与当前 Fragment View 对齐。
        this.context = context;
        this.inflater = LayoutInflater.from(context);
        this.rankingMode = rankingMode;
        this.deleteListener = deleteListener;
    }

    public void submit(List<GameRecord> records) {
        // Adapter 只负责“数据变了，通知列表刷新”；查询/排序在 ViewModel 的 Executor 里完成。
        // null 归一为空列表，使后续 getCount/getView 不需要重复判空。
        items = records == null ? Collections.emptyList() : records;
        // LiveData 观察者运行在主线程，因此这里满足 notifyDataSetChanged 的 UI 线程要求。
        notifyDataSetChanged();
    }

    /** BaseAdapter 四个必写方法之一：列表行数（课件 p8）。 */
    @Override
    public int getCount() {
        // ListView 依据该值决定需要请求多少个位置。
        return items.size();
    }

    /** 返回指定位置的数据；删除按钮的回调也靠它拿到 GameRecord。 */
    @Override
    public GameRecord getItem(int position) {
        // position 是当前排序结果中的位置，不等于数据库主键。
        return items.get(position);
    }

    /** 主键来自 SQLite 的 _id；配合 hasStableIds=true，ListView 能识别刷新前后的同一数据项。 */
    @Override
    public long getItemId(int position) {
        // 返回 SQLite _id，而不是 position，删除前后同一记录的 id 不变。
        return items.get(position).getId();
    }

    /** BaseAdapter 默认 false；我们的行 id 来自数据库且不会因删除重排，可显式声明稳定。 */
    @Override
    public boolean hasStableIds() {
        return true;
    }

    /**
     * 核心方法（课件 p9）：convertView 为空才 inflate，否则复用；ViewHolder 缓存行内控件；
     * 每次都必须重新 setText/换背景，否则复用的行会带着上一行的数据。
     */
    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        // 用局部变量接住可复用旧行；null 才创建新行。
        View view = convertView;
        ViewHolder holder;
        if (view == null) {
            // inflate(..., parent, false) 读取父容器 LayoutParams，但不立即挂到 ListView。
            view = inflater.inflate(R.layout.item_record, parent, false);
            // 首次查找所有子控件并缓存到 holder。
            holder = new ViewHolder(view);
            // tag 与该行 View 一起进入 ListView 回收池。
            view.setTag(holder);
        } else {
            // convertView 是 ListView 回收的离屏行；从 tag 取缓存控件，避免重复 findViewById。
            holder = (ViewHolder) view.getTag();
        }

        // 每次复用都重新取得当前位置数据，不能沿用旧行实体。
        GameRecord record = items.get(position);
        // 只有排行榜第一行使用冠军高亮样式。
        boolean top = rankingMode && position == 0;
        view.setBackgroundResource(top ? R.drawable.bg_arcade_row_top : R.drawable.bg_arcade_row);

        // 用户看到的名次从 1 开始；position 是从 0 开始的数组下标。
        holder.rank.setText(String.valueOf(position + 1));
        holder.rank.setTextColor(context.getColor(top ? R.color.arcade_orange : R.color.arcade_ink));
        holder.name.setText(record.getName());
        holder.score.setText(String.valueOf(record.getScore()));

        // 公共展示值先格式化一次，两个模式复用。
        String difficulty = DifficultyLabels.of(context, record.getInitialDifficulty());
        String duration = formatDuration(record.getGameTime());
        if (rankingMode) {
            // 排行榜主副信息压成一行，第二副信息 View 必须隐藏，防止复用残留。
            holder.meta.setText(context.getString(R.string.record_meta_ranking,
                    difficulty, record.getEnemiesKilled(), duration));
            holder.metaSub.setVisibility(View.GONE);
        } else {
            holder.meta.setText(context.getString(R.string.record_meta_record,
                    difficulty, record.getDifficulty(), record.getEnemiesKilled()));
            // 非法/旧数据没有时间戳时显示 --，不把 1970 年展示给用户。
            String recordedAt = record.getRecordTime() > 0
                    ? dateFormat.format(new Date(record.getRecordTime())) : "--";
            holder.metaSub.setText(context.getString(R.string.record_meta_record_sub,
                    duration, recordedAt));
            holder.metaSub.setVisibility(View.VISIBLE);
        }

        // 删除按钮读屏文案带昵称和分数，多个相同图标也能区分。
        holder.delete.setContentDescription(context.getString(
                R.string.record_delete_desc, record.getName(), record.getScore()));
        // lambda 捕获当前 record；行复用时本方法会覆盖为新实体的监听器。
        holder.delete.setOnClickListener(v -> deleteListener.onDelete(record));
        return view;
    }

    static String formatDuration(long milliseconds) {
        // 负时长按 0 处理，再把毫秒截断到整秒。
        long totalSeconds = Math.max(0L, milliseconds / 1000L);
        // 商是分钟，余数是 0..59 秒。
        long minutes = totalSeconds / 60L;
        long seconds = totalSeconds % 60L;
        return String.format(Locale.getDefault(), "%02d:%02d", minutes, seconds);
    }

    /** 行内控件缓存；避免每次 getView 都 findViewById（课件 p9 的 ViewHolder 做法）。 */
    private static final class ViewHolder {
        final TextView rank;
        final TextView name;
        final TextView meta;
        final TextView metaSub;
        final TextView score;
        final TextView delete;

        ViewHolder(View row) {
            // findViewById 只在新建行时执行一次，滚动复用不再遍历 View 树。
            rank = row.findViewById(R.id.textRank);
            name = row.findViewById(R.id.textName);
            meta = row.findViewById(R.id.textMeta);
            metaSub = row.findViewById(R.id.textMetaSub);
            score = row.findViewById(R.id.textScore);
            delete = row.findViewById(R.id.btnDelete);
            // 删除控件视觉上是 TextView，补充按钮语义和键盘可点击性。
            ArcadeAccessibility.asButton(delete);
        }
    }
}
