package com.milan.b01.ui.home

import android.content.Context
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.milan.b01.app.di.AppUseCases
import com.milan.b01.app.di.StatusMirrorHomeMirror

/**
 * 首页 ViewModel 的组装点：应用级依赖只在这里出现一次。
 *
 * 以前 `HomeViewModel` 自己是 `AndroidViewModel`，内部 `AppUseCases.of(application)` +
 * `StatusMirror.peek(getApplication())`；现在 ViewModel 只收接口，Context 与缓存细节
 * 留在组合根。以后要写 ViewModel 单测或换实现，只改这个工厂。
 */
fun homeViewModelFactory(context: Context): ViewModelProvider.Factory = viewModelFactory {
    initializer {
        val app = context.applicationContext
        HomeViewModel(
            useCases = AppUseCases.of(app),
            mirror = StatusMirrorHomeMirror(app),
        )
    }
}
