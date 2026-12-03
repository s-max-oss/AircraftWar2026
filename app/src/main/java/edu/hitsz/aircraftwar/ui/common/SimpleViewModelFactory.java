package edu.hitsz.aircraftwar.ui.common;

import androidx.annotation.NonNull;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import java.util.function.Supplier;

/**
 * 用 lambda 创建 ViewModel 的小工厂：ViewModel 需要 Repository 这类构造参数，
 * 又不想每个页面都写一个 Factory 类。
 */
public final class SimpleViewModelFactory implements ViewModelProvider.Factory {

    /** 延迟创建函数；只有 ViewModelStore 中没有实例时才会执行。 */
    private final Supplier<? extends ViewModel> creator;

    public SimpleViewModelFactory(Supplier<? extends ViewModel> creator) {
        // Supplier 把 Repository、GameRecord 等构造参数封装在调用处的 lambda 中。
        this.creator = creator;
    }

    @NonNull
    @Override
    @SuppressWarnings("unchecked")
    public <T extends ViewModel> T create(@NonNull Class<T> modelClass) {
        // ViewModelProvider 只在对应 Store 中没有实例时调用 Factory；配置变化通常直接返回旧实例。
        // 真正创建发生在 Provider 请求缺失实例时，而不是 Factory 构造时。
        ViewModel viewModel = creator.get();
        if (!modelClass.isInstance(viewModel)) {
            throw new IllegalArgumentException(
                    "Factory 创建了 " + viewModel.getClass().getName() + "，但请求的是 "
                            + modelClass.getName());
        }
        // 上面的运行时校验保证此处泛型强转安全；SuppressWarnings 只屏蔽类型擦除警告。
        return (T) viewModel;
    }
}
