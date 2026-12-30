package com.celsoazevedo.radiohz.testing

import android.os.Parcel
import androidx.lifecycle.SavedStateHandle

/**
 * What [handle] holds, as Android gives it back after the process ended: saved in a Bundle, as
 * Android asks for it, with what the handle's own savers give then, written to a parcel and read
 * again, in a new handle. A value a Bundle cannot hold fails here, as it would when Android saves
 * the state.
 */
fun throughAParcel(handle: SavedStateHandle): SavedStateHandle {
    val parcel = Parcel.obtain()
    try {
        parcel.writeBundle(handle.savedStateProvider().saveState())
        parcel.setDataPosition(0)
        return SavedStateHandle.createHandle(parcel.readBundle(null), null)
    } finally {
        parcel.recycle()
    }
}
