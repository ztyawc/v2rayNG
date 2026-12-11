package com.v2ray.ang.ui.server

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.QyProxyOptions
import com.v2ray.ang.dto.entities.QyProxyFragmentOptions
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.fmt.QyProxyFmt
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

// ExperimentalCoroutinesApi is needed for deterministic main-dispatcher tests.
// Remove this opt-in when setMain/resetMain and advanceUntilIdle are stable in the pinned coroutines-test version.
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class QyProxyEditorViewModelTest {
    private fun profile() = ProfileItem.create(EConfigType.QYPROXY).apply {
        remarks = "CN2 fixture"
        server = "198.51.100.7"
        serverPort = "7025"
        username = "test-user"
        password = "test-secret"
        subscriptionId = "stable-group"
        qyProxy = QyProxyOptions(sn = "test-device", gameId = 456, serverId = 123, gameArea = "hk")
    }

    @Test fun fragmentDefaultsOffAndRestoresEditsSavesAndReopensByGuid() = runTest {
        val d = StandardTestDispatcher(testScheduler); Dispatchers.setMain(d)
        var stored = profile()
        val handle = SavedStateHandle()
        try {
            val vm = QyProxyEditorViewModel(handle, { stored }, { guid, p -> stored = p; guid }, { "guid-1" }, d)
            vm.open("guid-1", "another-group", true)
            vm.onAction(QyProxyEditorAction.Fragment(true))
            assertFalse(vm.uiState.value.fragmentEnabled)
            advanceUntilIdle()
            assertFalse(vm.uiState.value.fragmentEnabled)
            assertEquals("50-100", vm.uiState.value.fields[QyProxyField.FragmentLength])
            vm.onAction(QyProxyEditorAction.Fragment(true))
            vm.onAction(QyProxyEditorAction.Edit(QyProxyField.FragmentLength, "64-128"))
            vm.onAction(QyProxyEditorAction.Edit(QyProxyField.FragmentInterval, "0-5"))
            vm.onAction(QyProxyEditorAction.Edit(QyProxyField.FragmentMaxSplit, "12"))
            vm.onAction(QyProxyEditorAction.Role(QyProxyFmt.CN2_DOWNLOAD))
            val restored = QyProxyEditorViewModel(handle, { stored }, { guid, p -> stored = p; guid }, { "guid-1" }, d)
            restored.open("guid-1", "", true); advanceUntilIdle()
            assertTrue(restored.uiState.value.fragmentEnabled)
            assertEquals("64-128", restored.uiState.value.fields[QyProxyField.FragmentLength])
            restored.onAction(QyProxyEditorAction.Save)
            restored.onAction(QyProxyEditorAction.Fragment(false))
            advanceUntilIdle()
            assertEquals("guid-1", restored.uiState.value.savedGuid)
            assertTrue(restored.uiState.value.restartService)
            assertEquals("stable-group", stored.subscriptionId)
            assertEquals(QyProxyFragmentOptions(true, "1-3", "64-128", "0-5", "12"), stored.qyProxy!!.tcpFragment)
            val reopen = QyProxyEditorViewModel(SavedStateHandle(), { stored }, { _, _ -> error("unexpected save") }, { "" }, d)
            reopen.open("guid-1", "", false); advanceUntilIdle()
            assertTrue(reopen.uiState.value.fragmentEnabled)
            assertEquals("64-128", reopen.uiState.value.fields[QyProxyField.FragmentLength])
            val other = QyProxyEditorViewModel(handle, { profile() }, { _, _ -> error("unexpected save") }, { "" }, d)
            other.open("guid-2", "", false); advanceUntilIdle()
            assertFalse(other.uiState.value.fragmentEnabled)
            assertEquals("50-100", other.uiState.value.fields[QyProxyField.FragmentLength])
        } finally { Dispatchers.resetMain() }
    }

    @Test fun switchingToPrimaryDisablesFragmentationAndIgnoresHiddenControls() = runTest {
        val d = StandardTestDispatcher(testScheduler); Dispatchers.setMain(d)
        var stored = profile().apply { qyProxy = qyProxy!!.copy(tcpFragment = QyProxyFragmentOptions(true, length = "64")) }
        try {
            val vm = QyProxyEditorViewModel(SavedStateHandle(), { stored }, { guid, p -> stored = p; guid }, { "" }, d)
            vm.open("guid-1", "", false); advanceUntilIdle()
            assertTrue(vm.uiState.value.fragmentEnabled)
            vm.onAction(QyProxyEditorAction.Role(QyProxyFmt.PRIMARY))
            assertFalse(vm.uiState.value.fragmentEnabled)
            vm.onAction(QyProxyEditorAction.Fragment(true))
            vm.onAction(QyProxyEditorAction.Edit(QyProxyField.FragmentLength, "128"))
            assertFalse(vm.uiState.value.fragmentEnabled)
            assertEquals("64", vm.uiState.value.fields[QyProxyField.FragmentLength])
            vm.onAction(QyProxyEditorAction.Role(QyProxyFmt.CN2))
            assertFalse(vm.uiState.value.fragmentEnabled)
            vm.onAction(QyProxyEditorAction.Role(QyProxyFmt.PRIMARY))
            vm.onAction(QyProxyEditorAction.Save); advanceUntilIdle()
            assertEquals(QyProxyFmt.PRIMARY, stored.qyProxy!!.role)
            assertFalse(stored.qyProxy!!.tcpFragment!!.enabled)
            assertEquals("64", stored.qyProxy!!.tcpFragment!!.length)
        } finally { Dispatchers.resetMain() }
    }

    @Test fun invalidEnabledFragmentParametersBlockSaveButDisablingKeepsNodeUsable() = runTest {
        val d = StandardTestDispatcher(testScheduler); Dispatchers.setMain(d)
        var writes = 0; var stored: ProfileItem? = null
        try {
            val vm = QyProxyEditorViewModel(SavedStateHandle(), { profile() }, { guid, p -> writes++; stored = p; guid }, { "" }, d)
            vm.open("guid-1", "", false); advanceUntilIdle()
            vm.onAction(QyProxyEditorAction.Edit(QyProxyField.FragmentLength, "ignored"))
            assertEquals("50-100", vm.uiState.value.fields[QyProxyField.FragmentLength])
            vm.onAction(QyProxyEditorAction.Fragment(true))
            for ((field, value) in listOf(QyProxyField.FragmentPackets to "tlshello", QyProxyField.FragmentLength to "0",
                QyProxyField.FragmentLength to "", QyProxyField.FragmentInterval to "1001", QyProxyField.FragmentMaxSplit to "0")) {
                vm.onAction(QyProxyEditorAction.Edit(field, value))
                vm.onAction(QyProxyEditorAction.Save)
                assertEquals(R.string.qyproxy_fragment_invalid, vm.uiState.value.error)
                assertFalse(vm.uiState.value.saving)
                assertEquals(0, writes)
                vm.onAction(QyProxyEditorAction.Edit(field, field.initial))
                assertNull(vm.uiState.value.error)
            }
            vm.onAction(QyProxyEditorAction.Edit(QyProxyField.FragmentLength, "unfinished"))
            vm.onAction(QyProxyEditorAction.Fragment(false))
            vm.onAction(QyProxyEditorAction.Save); advanceUntilIdle()
            assertEquals(1, writes)
            assertFalse(stored!!.qyProxy!!.tcpFragment!!.enabled)
            assertEquals("unfinished", stored.qyProxy!!.tcpFragment!!.length)
        } finally { Dispatchers.resetMain() }
    }

    @Test fun loadEditSaveAndReopenPreserveStableIdsAndRole() = runTest {
        val d = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(d)
        var stored = profile()
        try {
            val vm = QyProxyEditorViewModel(SavedStateHandle(), { assertEquals("guid-1", it); stored }, { guid, p ->
                assertEquals("guid-1", guid); stored = p; guid
            }, { "guid-1" }, d)
            assertTrue(vm.uiState.value.loading)
            vm.open("guid-1", "another-group", true)
            advanceUntilIdle()
            assertFalse(vm.uiState.value.loading)
            assertTrue(vm.uiState.value.ready)
            assertEquals("123", vm.uiState.value.fields[QyProxyField.ServerId])
            vm.onAction(QyProxyEditorAction.Role("cn2_download"))
            vm.onAction(QyProxyEditorAction.Edit(QyProxyField.GameArea, "sg"))
            vm.onAction(QyProxyEditorAction.Save)
            assertTrue(vm.uiState.value.saving)
            advanceUntilIdle()
            assertEquals("guid-1", vm.uiState.value.savedGuid)
            assertTrue(vm.uiState.value.restartService)
            assertEquals("stable-group", stored.subscriptionId)
            assertEquals("cn2_download", stored.qyProxy!!.role)
            assertEquals("sg", stored.qyProxy!!.gameArea)
            val reopen = QyProxyEditorViewModel(SavedStateHandle(), { stored }, { _, _ -> error("Unexpected save") }, { "" }, d)
            reopen.open("guid-1", "", false)
            advanceUntilIdle()
            assertEquals("cn2_download", reopen.uiState.value.role)
            assertEquals("sg", reopen.uiState.value.fields[QyProxyField.GameArea])
        } finally { Dispatchers.resetMain() }
    }

    @Test fun newEmptyAndInvalidFormsNeverWriteProfiles() = runTest {
        val d = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(d)
        try {
            val vm = QyProxyEditorViewModel(SavedStateHandle(), { error("Unexpected load") }, { _, _ -> error("Unexpected save") }, { "" }, d)
            vm.open("", "group-new", false)
            advanceUntilIdle()
            vm.onAction(QyProxyEditorAction.Save)
            assertEquals(R.string.qyproxy_invalid_config, vm.uiState.value.error)
            assertNull(vm.uiState.value.savedGuid)
            assertFalse(vm.uiState.value.saving)
            val invalid = QyProxyEditorViewModel(SavedStateHandle(), { profile() }, { _, _ -> error("Unexpected save") }, { "" }, d)
            invalid.open("guid-1", "", false)
            advanceUntilIdle()
            invalid.onAction(QyProxyEditorAction.Edit(QyProxyField.ServerId, "4294967296"))
            invalid.onAction(QyProxyEditorAction.Save)
            assertEquals(R.string.qyproxy_invalid_config, invalid.uiState.value.error)
            invalid.onAction(QyProxyEditorAction.Edit(QyProxyField.ServerId, "123"))
            assertNull(invalid.uiState.value.error)
            invalid.onAction(QyProxyEditorAction.Role("unknown"))
            invalid.onAction(QyProxyEditorAction.Save)
            assertEquals(R.string.qyproxy_invalid_config, invalid.uiState.value.error)
        } finally { Dispatchers.resetMain() }
    }

    @Test fun savedStateRestoresUnsavedNegotiationFieldsByProfileGuid() = runTest {
        val d = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(d)
        try {
            val handle = SavedStateHandle()
            val first = QyProxyEditorViewModel(handle, { profile() }, { _, _ -> error("Unexpected save") }, { "" }, d)
            first.open("guid-1", "", false)
            advanceUntilIdle()
            first.onAction(QyProxyEditorAction.Edit(QyProxyField.SN, "edited-device"))
            first.onAction(QyProxyEditorAction.Role("cn2_download"))
            val restored = QyProxyEditorViewModel(handle, { profile() }, { _, _ -> error("Unexpected save") }, { "" }, d)
            restored.open("guid-1", "", false)
            advanceUntilIdle()
            assertEquals("edited-device", restored.uiState.value.fields[QyProxyField.SN])
            assertEquals("cn2_download", restored.uiState.value.role)
            val different = QyProxyEditorViewModel(handle, { profile() }, { _, _ -> error("Unexpected save") }, { "" }, d)
            different.open("guid-2", "", false)
            advanceUntilIdle()
            assertEquals("test-device", different.uiState.value.fields[QyProxyField.SN])
            assertEquals("cn2", different.uiState.value.role)
        } finally { Dispatchers.resetMain() }
    }

    @Test fun newProfileSavesOnceAndIgnoresActionsDuringLoadSaveAndAfterSuccess() = runTest {
        val d = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(d)
        var writes = 0
        var stored: ProfileItem? = null
        try {
            val vm = QyProxyEditorViewModel(SavedStateHandle(), { error("Unexpected load") }, { guid, config ->
                assertEquals("", guid)
                writes++
                stored = config
                "guid-new"
            }, { "" }, d)
            vm.open("", "group-new", false)
            vm.open("other-guid", "other-group", true)
            vm.onAction(QyProxyEditorAction.Role("cn2_download"))
            vm.onAction(QyProxyEditorAction.Save)
            assertEquals("cn2", vm.uiState.value.role)
            advanceUntilIdle()
            mapOf(QyProxyField.Remarks to "new CN2", QyProxyField.Address to "198.51.100.7", QyProxyField.Port to "7025",
                QyProxyField.Username to "test-user", QyProxyField.Password to "test-secret", QyProxyField.SN to "new-device",
                QyProxyField.GameId to "456", QyProxyField.ServerId to "123")
                .forEach { (field, value) -> vm.onAction(QyProxyEditorAction.Edit(field, value)) }
            vm.onAction(QyProxyEditorAction.Role("cn2_download"))
            vm.onAction(QyProxyEditorAction.Save)
            vm.onAction(QyProxyEditorAction.Save)
            vm.onAction(QyProxyEditorAction.Edit(QyProxyField.SN, "late-device"))
            assertEquals("new-device", vm.uiState.value.fields[QyProxyField.SN])
            advanceUntilIdle()
            assertEquals("guid-new", vm.uiState.value.savedGuid)
            assertEquals("group-new", stored!!.subscriptionId)
            assertEquals("cn2_download", stored!!.qyProxy!!.role)
            assertFalse(vm.uiState.value.restartService)
            vm.onAction(QyProxyEditorAction.Save)
            vm.onAction(QyProxyEditorAction.Role("cn2"))
            advanceUntilIdle()
            assertEquals(1, writes)
            assertEquals("cn2_download", vm.uiState.value.role)
        } finally { Dispatchers.resetMain() }
    }

    @Test fun missingOrWrongProfileAndEmptySaveIdCannotReportSuccess() = runTest {
        val d = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(d)
        val level = LogUtil::class.java.getDeclaredField("cachedMinPriority").apply { isAccessible = true }
        val previous = level.getInt(LogUtil)
        level.setInt(LogUtil, Int.MAX_VALUE)
        try {
            for (loaded in listOf(null, ProfileItem.create(EConfigType.SOCKS))) {
                val vm = QyProxyEditorViewModel(SavedStateHandle(), { loaded }, { _, _ -> error("Unexpected save") }, { "" }, d)
                vm.open("guid-1", "", false)
                advanceUntilIdle()
                assertFalse(vm.uiState.value.ready)
                assertEquals(R.string.toast_failure, vm.uiState.value.error)
                vm.onAction(QyProxyEditorAction.Save)
                assertNull(vm.uiState.value.savedGuid)
            }
            val emptyId = QyProxyEditorViewModel(SavedStateHandle(), { profile() }, { _, _ -> "" }, { "" }, d)
            emptyId.open("guid-1", "", false)
            advanceUntilIdle()
            emptyId.onAction(QyProxyEditorAction.Save)
            advanceUntilIdle()
            assertEquals(R.string.toast_failure, emptyId.uiState.value.error)
            assertFalse(emptyId.uiState.value.saving)
            assertNull(emptyId.uiState.value.savedGuid)
        } finally { level.setInt(LogUtil, previous); Dispatchers.resetMain() }
    }

    @Test fun ownerDestructionCancelsPendingLoad() = runTest {
        val d = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(d)
        var called = false
        try {
            val vm = QyProxyEditorViewModel(SavedStateHandle(), { called = true; profile() }, { _, _ -> error("Unexpected save") }, { "" }, d)
            val owner = ViewModelStore()
            owner.put("qyproxy-editor", vm)
            vm.open("guid-1", "", false)
            owner.clear()
            advanceUntilIdle()
            assertFalse(called)
            assertFalse(vm.uiState.value.ready)
            assertNull(vm.uiState.value.savedGuid)
        } finally { Dispatchers.resetMain() }
    }

    @Test fun primarySelectionSavesAndReopensPersonalCredentialsAndZoneByGuid() = runTest {
        val d = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(d)
        var stored = profile()
        try {
            val handle = SavedStateHandle()
            val vm = QyProxyEditorViewModel(handle, { stored }, { guid, config ->
                assertEquals("primary-guid", guid)
                stored = config
                guid
            }, { "primary-guid" }, d)
            assertTrue(vm.uiState.value.loading)
            assertEquals("cn2", vm.uiState.value.role)
            vm.open("primary-guid", "", true)
            advanceUntilIdle()
            vm.onAction(QyProxyEditorAction.Role("primary"))
            vm.onAction(QyProxyEditorAction.Edit(QyProxyField.Password, "personal-node-password"))
            vm.onAction(QyProxyEditorAction.Edit(QyProxyField.Zone, "sg"))
            val restored = QyProxyEditorViewModel(handle, { stored }, { guid, config ->
                stored = config
                guid
            }, { "primary-guid" }, d)
            restored.open("primary-guid", "", true)
            advanceUntilIdle()
            assertEquals("primary", restored.uiState.value.role)
            restored.onAction(QyProxyEditorAction.Save)
            assertTrue(restored.uiState.value.saving)
            advanceUntilIdle()
            assertEquals("primary-guid", restored.uiState.value.savedGuid)
            assertTrue(restored.uiState.value.restartService)
            assertEquals("stable-group", stored.subscriptionId)
            assertEquals("primary", stored.qyProxy!!.role)
            assertEquals("personal-node-password", stored.password)
            assertEquals("hk", stored.qyProxy!!.gameArea)
            assertEquals("sg", stored.qyProxy!!.zone)
            val reopen = QyProxyEditorViewModel(SavedStateHandle(), { stored }, { _, _ -> error("Unexpected save") }, { "" }, d)
            reopen.open("primary-guid", "", false)
            advanceUntilIdle()
            assertEquals("primary", reopen.uiState.value.role)
            assertEquals("sg", reopen.uiState.value.fields[QyProxyField.Zone])
        } finally { Dispatchers.resetMain() }
    }

    @Test fun loadAndSaveFailuresPublishErrorAndAllowSaveRetry() = runTest {
        val d = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(d)
        val logLevel = LogUtil::class.java.getDeclaredField("cachedMinPriority").apply { isAccessible = true }
        val oldLevel = logLevel.getInt(LogUtil)
        logLevel.setInt(LogUtil, Int.MAX_VALUE)
        try {
            val failed = QyProxyEditorViewModel(SavedStateHandle(), { error("Injected load failure") }, { _, _ -> error("Unexpected save") }, { "" }, d)
            failed.open("guid-1", "", false)
            advanceUntilIdle()
            assertEquals(R.string.toast_failure, failed.uiState.value.error)
            assertFalse(failed.uiState.value.loading)
            assertFalse(failed.uiState.value.ready)
            var reject = true
            var writes = 0
            val vm = QyProxyEditorViewModel(SavedStateHandle(), { profile() }, { _, _ ->
                writes++; if (reject) error("Injected save failure") else "guid-1"
            }, { "other-guid" }, d)
            vm.open("guid-1", "", true)
            advanceUntilIdle()
            vm.onAction(QyProxyEditorAction.Save)
            advanceUntilIdle()
            assertEquals(R.string.toast_failure, vm.uiState.value.error)
            assertFalse(vm.uiState.value.saving)
            assertNull(vm.uiState.value.savedGuid)
            reject = false
            vm.onAction(QyProxyEditorAction.Save)
            advanceUntilIdle()
            assertEquals("guid-1", vm.uiState.value.savedGuid)
            assertFalse(vm.uiState.value.restartService)
            assertEquals(2, writes)
        } finally { logLevel.setInt(LogUtil, oldLevel); Dispatchers.resetMain() }
    }
}
