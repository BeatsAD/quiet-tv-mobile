package home.quiet.mobile.ui

import androidx.compose.runtime.Composable
import home.quiet.mobile.task.AssistantState
import home.quiet.mobile.task.AssistantViewModel

@Composable fun PersonalScreen(
    route: String,
    state: AssistantState,
    model: AssistantViewModel,
    go: (String) -> Unit,
    back: () -> Unit,
    manage: () -> Unit = {},
) {
    if (route == "personal-child") {
        ChildModeScreen(state, model, go, manage)
        return
    }
    Personal211Hub(route, state, model, go, back, manage)
}
