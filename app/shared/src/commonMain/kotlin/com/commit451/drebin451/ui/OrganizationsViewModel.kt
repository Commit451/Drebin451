package com.commit451.drebin451.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.commit451.drebin451.api.Api
import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.Organization
import com.commit451.drebin451.model.PaginatedResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class OrganizationsState(
    val organizations: List<Organization> = emptyList(),
    val projects: List<App> = emptyList(),
    val expandedId: String? = null,
    val busy: Boolean = false,
    val error: String? = null,
)

/** The picker needs every owned project, not just the first page visible on Home. */
internal suspend fun organizationProjects(fetch: suspend (String?) -> PaginatedResponse<App>): List<App> {
    val projects = mutableMapOf<String, App>()
    val seen = mutableSetOf<String>()
    var token: String? = null
    do {
        val page = fetch(token)
        page.items.forEach { projects[it.id] = it }
        token = page.nextPageToken
        check(token == null || seen.add(token)) { "Repeated project page token" }
    } while (token != null)
    return projects.values.sortedBy { it.displayName.lowercase() }
}

internal class OrganizationsViewModel(
    private val fetchOrganizations: suspend () -> List<Organization> = Api::organizations,
    private val fetchProjects: suspend (String?) -> PaginatedResponse<App> = { Api.apps(pageToken = it, pageSize = 50) },
) : ViewModel() {
    private val _state = MutableStateFlow(OrganizationsState())
    val state = _state.asStateFlow()

    init { refresh() }

    fun expand(id: String) = _state.update { it.copy(expandedId = if (id == it.expandedId) null else id) }

    fun refresh() = runRequest { reload() }

    fun create(name: String) = runRequest {
        val created = Api.createOrganization(name.trim())
        _state.update { it.copy(expandedId = created.id) }
        reload()
    }

    fun addMember(id: String, emailOrId: String) = runRequest {
        Api.addOrganizationMember(id, emailOrId.trim())
        reload(refreshProjects = false)
    }

    fun removeMember(id: String, uid: String) = runRequest {
        Api.removeOrganizationMember(id, uid)
        AppListEvents.notifyChanged()
        reload(refreshProjects = false)
    }

    fun assign(id: String, project: App, assigned: Boolean) = runRequest {
        Api.assignOrganizationProject(id, project.projectId, assigned)
        _state.update { state ->
            state.copy(projects = state.projects.map { app ->
                if (app.id != project.id) app else app.copy(
                    organizationIds = if (assigned) (app.organizationIds + id).distinct() else app.organizationIds - id,
                )
            })
        }
        AppListEvents.notifyChanged()
    }

    fun delete(id: String) = runRequest {
        Api.deleteOrganization(id)
        AppListEvents.notifyChanged()
        reload()
    }

    private suspend fun reload(refreshProjects: Boolean = true) {
        val orgs = fetchOrganizations()
        val projects = when {
            orgs.none { it.isOwner } -> emptyList()
            !refreshProjects -> _state.value.projects
            else -> organizationProjects(fetchProjects)
        }
        _state.update { state ->
            state.copy(
                organizations = orgs,
                projects = projects,
                expandedId = state.expandedId?.takeIf { id -> orgs.any { it.id == id } },
            )
        }
    }

    private fun runRequest(action: suspend () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                _state.update { it.copy(error = failure.message ?: "Couldn't update organizations.") }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }
}
