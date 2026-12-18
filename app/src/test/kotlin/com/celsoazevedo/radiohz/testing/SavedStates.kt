package com.celsoazevedo.radiohz.testing

import android.os.Bundle
import android.os.Parcel
import androidx.lifecycle.SavedStateHandle
import java.io.Serializable

/**
 * What [handle] holds, as Android gives it back after the process ended: put in a Bundle, written
 * to a parcel and read again, in a new handle. A value a Bundle cannot hold fails here, as it would
 * when Android saves the state.
 */
fun throughAParcel(handle: SavedStateHandle): SavedStateHandle {
    val bundle = Bundle()
    handle.keys().forEach { key ->
        when (val value = handle.get<Any>(key)) {
            null -> bundle.putString(key, null)
            is String -> bundle.putString(key, value)
            is Serializable -> bundle.putSerializable(key, value)
            else -> error("$key holds $value, which a Bundle cannot")
        }
    }
    val parcel = Parcel.obtain()
    try {
        parcel.writeBundle(bundle)
        parcel.setDataPosition(0)
        val back = checkNotNull(parcel.readBundle(SavedStateHandle::class.java.classLoader))
        @Suppress("DEPRECATION")
        return SavedStateHandle(back.keySet().associateWith { back.get(it) })
    } finally {
        parcel.recycle()
    }
}
