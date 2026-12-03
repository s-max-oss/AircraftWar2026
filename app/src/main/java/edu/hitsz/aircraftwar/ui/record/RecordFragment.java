package edu.hitsz.aircraftwar.ui.record;

import android.content.pm.ApplicationInfo;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.List;

import edu.hitsz.aircraftwar.R;
import edu.hitsz.aircraftwar.core.record.GameRecord;
import edu.hitsz.aircraftwar.data.repository.RecordRepository;
import edu.hitsz.aircraftwar.databinding.FragmentRecordBinding;
import edu.hitsz.aircraftwar.ui.MainActivity;
import edu.hitsz.aircraftwar.ui.common.ArcadeAccessibility;
import edu.hitsz.aircraftwar.ui.common.RecordListAdapter;
import edu.hitsz.aircraftwar.ui.common.SimpleViewModelFactory;

/**
 * 记录页：全部记录按时间倒序，支持单条删除与清空。
 *
 * <p>比课件示例多这一页的原因：桌面版有 {@code RecordPanel}（序号/难度/时间/删除/清空），
 * 迁移对照表里要对得上；排行榜页只承载“按分数排名”，记录页承载“全部流水”。
 * debug 构建多一个“生成 1000 条”入口，专门用于性能验收，release 不显示。
 */
public class RecordFragment extends Fragment {

    /** 性能验收固定造 1000 条，与 docs/05 的设备测试口径一致。 */
    private static final int SEED_COUNT = 1000;

    /** 仅在当前 View 生命周期内有效。 */
    private FragmentRecordBinding binding;
    /** 记录模式的 ListView Adapter。 */
    private RecordListAdapter adapter;
    /** 管理异步存储任务与页面列表状态。 */
    private RecordViewModel viewModel;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        // ViewBinding 根据 fragment_record.xml 生成类型安全字段，无需 findViewById。
        binding = FragmentRecordBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        // 两个街机样式 TextView 通过辅助方法声明成可访问按钮。
        ArcadeAccessibility.asButton(binding.btnBack);
        ArcadeAccessibility.asButton(binding.btnClear);
        // 弹出当前记录页，回到回退栈中的主菜单。
        binding.btnBack.setOnClickListener(v ->
                NavHostFragment.findNavController(this).popBackStack());

        // 从单 Activity 宿主取得同一份 Repository。
        RecordRepository repository = ((MainActivity) requireActivity()).records();
        // 与排行榜同一套模式：Fragment 只观察 LiveData，查库在 ViewModel 的 Executor。
        viewModel = new ViewModelProvider(this,
                new SimpleViewModelFactory(() -> new RecordViewModel(repository)))
                .get(RecordViewModel.class);

        // false 表示记录流水模式：显示记录时间/终局等级且不高亮第一名。
        adapter = new RecordListAdapter(requireContext(), false, this::deleteRecord);
        binding.listRecords.setAdapter(adapter);
        // 0 条时 ListView 自动显示空态；不要让 Adapter 自己造一行“暂无记录”。
        binding.listRecords.setEmptyView(binding.emptyState);

        // 观察者随 View 自动解绑，后台结果不会写进已销毁的旧页面。
        viewModel.items().observe(getViewLifecycleOwner(), this::render);
        binding.btnClear.setOnClickListener(v -> confirmClear());
        // 数据库首轮结果返回前先显示 0，避免保留布局预览占位值。
        binding.textCount.setText(getString(R.string.record_count, 0));

        // 造数入口只在 debug 构建出现：release 包不暴露 1000 条测试数据按钮。
        if (isDebuggable()) {
            // FLAG_DEBUGGABLE 来自当前安装包的 build type；release 即使布局含按钮也不会显示。
            binding.btnSeed.setVisibility(View.VISIBLE);
            binding.btnSeed.setOnClickListener(v -> {
                // 提交批量任务后立即提示；真正插入和刷新异步完成。
                viewModel.seedSamples(SEED_COUNT);
                Toast.makeText(requireContext(), R.string.record_seed_started,
                        Toast.LENGTH_SHORT).show();
            });
        }
    }

    private void render(List<GameRecord> records) {
        // LiveData 在主线程回调，可安全通知 ListView 重绘。
        adapter.submit(records);
        binding.textCount.setText(getString(R.string.record_count, records.size()));
    }

    private void deleteRecord(GameRecord record) {
        // Adapter 回传的是当前行实体，ViewModel 从中取稳定 _id。
        viewModel.delete(record);
        Toast.makeText(requireContext(), R.string.record_deleted, Toast.LENGTH_SHORT).show();
    }

    private void confirmClear() {
        // 清空是破坏性操作（排行榜一起清），必须二次确认；MaterialAlertDialogBuilder 是
        // Material 组件库对 AlertDialog 的封装，主题由 AppTheme 提供。
        // Builder 链式配置标题、正文和两个动作，show 后才真正创建并展示 Dialog。
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.record_clear_title)
                .setMessage(R.string.record_clear_message)
                .setNegativeButton(R.string.record_clear_cancel, null)
                .setPositiveButton(R.string.record_clear_ok, (dialog, which) -> {
                    // 只有明确点击确定才把破坏性动作交给 ViewModel。
                    viewModel.clearAll();
                    Toast.makeText(requireContext(), R.string.record_cleared,
                            Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private boolean isDebuggable() {
        // 不引入 BuildConfig：直接读 ApplicationInfo 的 FLAG_DEBUGGABLE，debug/release 都成立。
        // 位与结果非 0 表示清单中的 debuggable 标志已设置。
        return (requireContext().getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
    }

    @Override
    public void onDestroyView() {
        // 与排行榜页同理：Fragment 视图销毁后不再持有 Binding / Adapter。
        binding = null;
        adapter = null;
        super.onDestroyView();
    }
}
