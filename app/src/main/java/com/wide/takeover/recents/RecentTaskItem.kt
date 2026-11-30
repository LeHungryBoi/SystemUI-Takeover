package com.wide.takeover.recents

import android.os.Parcel
import android.os.Parcelable

data class RecentTaskItem(
    val taskId: Int,
    val packageName: String,
    val className: String,
    val label: String,
    val isCurrentTask: Boolean = false,
    val lastActiveTime: Long = 0L,
) : Parcelable {

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeInt(taskId)
        dest.writeString(packageName)
        dest.writeString(className)
        dest.writeString(label)
        dest.writeInt(if (isCurrentTask) 1 else 0)
        dest.writeLong(lastActiveTime)
    }

    companion object CREATOR : Parcelable.Creator<RecentTaskItem> {
        override fun createFromParcel(source: Parcel): RecentTaskItem = RecentTaskItem(
            taskId = source.readInt(),
            packageName = source.readString().orEmpty(),
            className = source.readString().orEmpty(),
            label = source.readString().orEmpty(),
            isCurrentTask = source.readInt() != 0,
            lastActiveTime = source.readLong(),
        )

        override fun newArray(size: Int): Array<RecentTaskItem?> = arrayOfNulls(size)
    }
}
