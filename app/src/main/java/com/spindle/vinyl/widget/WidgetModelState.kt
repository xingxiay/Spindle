package com.spindle.vinyl.widget

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.glance.state.GlanceStateDefinition
import com.spindle.vinyl.core.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.io.File

/**
 *  The widget's Glance state: the current [WidgetModel] - [WidgetStore]'s snapshot plus the look
 *  from the settings - read-only. Glance reads it when a session starts and again for every
 *  update()/updateAll() of a running one, so [WidgetSync]'s updateAll is the single path by which
 *  changes reach the widget (a session that observed the store itself would render each change twice).
 */
internal object WidgetModelState : GlanceStateDefinition<WidgetModel> {
    override suspend fun getDataStore(context: Context, fileKey: String): DataStore<WidgetModel> =
        Source(context.applicationContext)

    /** Nothing is stored per widget; Glance only uses this to delete the (never created) file. */
    override fun getLocation(context: Context, fileKey: String): File = File(context.noBackupFilesDir, "glance_unused_$fileKey")

    private class Source(context: Context) : DataStore<WidgetModel> {
        override val data: Flow<WidgetModel> = flow {
            val looks = SettingsRepository.get(context).settings.map(SurfaceLook::of).distinctUntilChanged()
            emitAll(combine(WidgetStore.get(context).state, looks, ::WidgetModel))
        }.flowOn(Dispatchers.IO)

        override suspend fun updateData(transform: suspend (t: WidgetModel) -> WidgetModel): WidgetModel =
            throw UnsupportedOperationException("The widget model is written by WidgetSync")
    }
}
