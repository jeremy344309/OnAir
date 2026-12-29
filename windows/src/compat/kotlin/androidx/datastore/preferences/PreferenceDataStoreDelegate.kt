package androidx.datastore.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import java.io.File
import kotlin.properties.ReadOnlyProperty

/** The settings' file, opened once. */
fun preferencesDataStore(name: String): ReadOnlyProperty<Context, DataStore<Preferences>> {
    var made: DataStore<Preferences>? = null
    return ReadOnlyProperty { c, _ -> synchronized(name) { made ?: PreferenceDataStoreFactory.create(corruptionHandler = null) { File(c.applicationContext.filesDir, "datastore/$name.preferences_pb").also { it.parentFile.mkdirs() } }.also { made = it } } }
}
