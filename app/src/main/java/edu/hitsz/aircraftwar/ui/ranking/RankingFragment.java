package edu.hitsz.aircraftwar.ui.ranking;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;

import java.util.List;

import edu.hitsz.aircraftwar.R;
import edu.hitsz.aircraftwar.core.record.GameRecord;
import edu.hitsz.aircraftwar.data.repository.RecordRepository;
import edu.hitsz.aircraftwar.databinding.FragmentRankingBinding;
import edu.hitsz.aircraftwar.ui.MainActivity;
import edu.hitsz.aircraftwar.ui.common.ArcadeAccessibility;
import edu.hitsz.aircraftwar.ui.common.RecordListAdapter;
import edu.hitsz.aircraftwar.ui.common.SimpleViewModelFactory;

/**
 * 排行榜页：视角只做三件事——切筛选、把查询结果交给 Adapter、删除后提示。
 *
 * <p>对应 {@code 实验4.pdf} p3 的“开发排行榜页面 / 展示 / 删除”三条；数据来自
 * {@link RankingViewModel} 的 LiveData，页面不直接碰 Cursor 或 SQLiteDatabase。
 */
public class RankingFragment extends Fragment {

    /** 排行榜视图树的类型安全引用。 */
    private FragmentRankingBinding binding;
    /** ListView 的行创建与数据绑定器。 */
    private RecordListAdapter adapter;
    /** 筛选状态和异步数据库查询的持有者。 */
    private RankingViewModel viewModel;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        // false 表示只按父容器参数创建 View，不由 inflater 立即挂载；FragmentManager 会负责挂载。
        binding = FragmentRankingBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        // XML 中的 TextView 为实现街机外观，代码补充按钮/单选项语义。
        ArcadeAccessibility.asButton(binding.btnBack);
        ArcadeAccessibility.asSingleChoice(binding.chipAll);
        ArcadeAccessibility.asSingleChoice(binding.chipSimple);
        ArcadeAccessibility.asSingleChoice(binding.chipNormal);
        ArcadeAccessibility.asSingleChoice(binding.chipHard);

        // popBackStack 返回创建排行榜之前的菜单页，不新建一份菜单。
        binding.btnBack.setOnClickListener(v ->
                NavHostFragment.findNavController(this).popBackStack());

        // Activity 提供全局唯一仓库，两个列表页与结算页访问同一数据库。
        RecordRepository repository = ((MainActivity) requireActivity()).records();
        // ViewModel 跟着 Fragment 生命周期；LiveData 只在页面 STARTED 后回调，
        // 旋转/回前台不会在主线程重新查库（查询在 ViewModel 的 Executor 里）。
        viewModel = new ViewModelProvider(this,
                new SimpleViewModelFactory(() -> new RankingViewModel(repository)))
                .get(RankingViewModel.class);

        // true 开启排行榜模式：按位置显示名次并高亮第一名。
        adapter = new RecordListAdapter(requireContext(), true, this::deleteRecord);
        // setAdapter 建立 ListView→Adapter 的拉取关系；列表需要行时会回调 getView。
        binding.listRanking.setAdapter(adapter);
        // 0 条时 ListView 自动显示 emptyState（课件 p4 的“暂无记录”空态）。
        binding.listRanking.setEmptyView(binding.emptyState);

        // LiveData 在主线程分发，render 内可安全调用 Adapter.notifyDataSetChanged。
        viewModel.items().observe(getViewLifecycleOwner(), this::render);

        // 四个胶囊对应 0/1/2/3；0 是“全部”，与 RecordRepository.ALL_DIFFICULTIES 一致。
        binding.chipAll.setOnClickListener(v -> selectFilter(RecordRepository.ALL_DIFFICULTIES));
        binding.chipSimple.setOnClickListener(v -> selectFilter(1));
        binding.chipNormal.setOnClickListener(v -> selectFilter(2));
        binding.chipHard.setOnClickListener(v -> selectFilter(3));

        renderFilter(viewModel.currentDifficulty());
    }

    private void render(List<GameRecord> records) {
        // 先交给 Adapter 刷新行，再同步更新页面总数文案。
        adapter.submit(records);
        binding.textCount.setText(getString(R.string.ranking_count, records.size()));
    }

    private void selectFilter(int difficulty) {
        // 立即更新点击反馈；真实数据随后由 LiveData 异步送达。
        renderFilter(difficulty);
        viewModel.selectDifficulty(difficulty);
    }

    private void renderFilter(int difficulty) {
        // 选中态同时改背景和 selected；读屏通过 ArcadeAccessibility 报告为 RadioButton。
        applyChip(binding.chipAll, difficulty == RecordRepository.ALL_DIFFICULTIES);
        applyChip(binding.chipSimple, difficulty == 1);
        applyChip(binding.chipNormal, difficulty == 2);
        applyChip(binding.chipHard, difficulty == 3);
    }

    private static void applyChip(TextView chip, boolean selected) {
        // 两套 drawable 给出明确视觉反馈，selected 属性供无障碍服务读取。
        chip.setBackgroundResource(selected
                ? R.drawable.bg_arcade_selected : R.drawable.bg_arcade_pill);
        chip.setSelected(selected);
    }

    private void deleteRecord(GameRecord record) {
        // ViewModel 用数据库主键删除；Toast 只说明请求已提交。
        viewModel.delete(record);
        Toast.makeText(requireContext(), R.string.record_deleted, Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onDestroyView() {
        // ViewBinding 持有整棵视图树；Fragment 视图销毁必须置空，否则页面不可见时仍持有 View。
        // Adapter 保存 Context 和行回调，也随 View 一起解除引用。
        binding = null;
        adapter = null;
        super.onDestroyView();
    }
}
