package com.milan.b01.ui.login

import android.content.Context
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.milan.b01.app.di.AppUseCases

/**
 * 登录 ViewModel 的组装点：应用级依赖只在这里出现一次。
 *
 * 这样 `LoginViewModel` 不再是 `AndroidViewModel`，也不需要 `getApplication()`；
 * UI 层不 import `AuthApi`、`SessionRepository` 或数美 SDK。
 */
fun loginViewModelFactory(context: Context): ViewModelProvider.Factory = viewModelFactory {
    initializer {
        val useCases = AppUseCases.of(context.applicationContext)
        LoginViewModel(
            auth = useCases.auth,
            backgroundTasks = useCases.backgroundTasks,
        )
    }
}
