package com.commit451.drebin451.navigation

import com.commit451.drebin451.model.App

internal class AppNavigator(
    private val backStack: MutableList<AppRoute>,
    private val history: AppNavigationHistory = platformAppNavigationHistory(),
) {
    private var backInterceptor: (() -> Boolean)? = null
    private var bypassNextBrowserBackInterceptor = false
    private val forwardStack = mutableListOf<AppRoute>()
    private var lastPoppedRoute: AppRoute? = null

    /**
     * Returns the route just left by a pop, then clears it. Screens resuming underneath can check
     * whether the return came from a screen that should not trigger a list refresh.
     */
    internal fun consumeLastPoppedRoute(): AppRoute? {
        val route = lastPoppedRoute
        lastPoppedRoute = null
        return route
    }

    fun pop() {
        pop(allowInterception = true)
    }

    /** Leaves the current route even when contextual UI is consuming user Back gestures. */
    fun popIgnoringInterceptor() {
        pop(allowInterception = false)
    }

    private fun pop(allowInterception: Boolean) {
        if (allowInterception && backInterceptor?.invoke() == true) return
        if (backStack.size <= 1) return

        if (!allowInterception) bypassNextBrowserBackInterceptor = true
        if (!history.requestBack()) {
            bypassNextBrowserBackInterceptor = false
            popBackStack()
        }
    }

    /**
     * Installs the current route's contextual Back handler. Returning true consumes Back without
     * leaving the route. The returned callback removes this exact handler.
     */
    fun interceptBack(interceptor: () -> Boolean): () -> Unit {
        backInterceptor = interceptor
        return {
            if (backInterceptor === interceptor) backInterceptor = null
        }
    }

    /** A direct release link has no project below it; a history row already has one. */
    fun openProject(app: App) {
        val previous = backStack.getOrNull(backStack.lastIndex - 1) as? AppDetailRoute
        if (previous?.app?.id == app.id) pop() else push(AppDetailRoute(app))
    }

    fun push(route: AppRoute) {
        backStack.add(route)
        // A browser push truncates forward entries, so they can no longer be restored.
        forwardStack.clear()
        history.pushEntry()
    }

    fun replaceAll(route: AppRoute) {
        backStack.clear()
        forwardStack.clear()
        lastPoppedRoute = null
        backStack.add(route)
        history.replaceEntry()
    }

    internal fun popFromBrowser() {
        popFromBrowser(isForward = false)
    }

    internal fun popFromBrowser(isForward: Boolean) {
        if (isForward) {
            // Browser moved forward into an entry created earlier in this session.
            val route = forwardStack.removeLastOrNull() ?: return
            backStack.add(route)
            return
        }
        if (bypassNextBrowserBackInterceptor) {
            bypassNextBrowserBackInterceptor = false
            popBackStack()
            return
        }
        if (backInterceptor?.invoke() == true) {
            // The browser already moved back before popstate fired. Restore a matching entry when
            // contextual UI consumes Back so browser and in-memory history stay aligned. The
            // replacement push also discards any browser forward entries.
            forwardStack.clear()
            history.pushEntry()
            return
        }
        popBackStack()
    }

    private fun popBackStack() {
        if (backStack.size > 1) {
            backStack.removeLastOrNull()?.let {
                forwardStack.add(it)
                lastPoppedRoute = it
            }
        }
    }
}
