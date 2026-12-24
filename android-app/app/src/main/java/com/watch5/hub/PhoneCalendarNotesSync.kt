package com.watch5.hub

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import android.provider.DocumentsContract
import androidx.core.content.ContextCompat
import java.util.Calendar

/**
 * Direct on-device synchronization for:
 * 1) Android System Calendars (Google Calendar, Xiaomi Calendar, Samsung, Outlook...) via CalendarContract
 * 2) Local Markdown / Text Notes folders (Obsidian, Markor, Syncthing...) via Storage Access Framework (SAF)
 * 3) 1-Tap Shared Notes from any Android app (Xiaomi Notes, Google Keep, Notion, Zalo...) via ACTION_SEND
 */
object PhoneCalendarNotesSync {

    fun hasCalendarPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context, Manifest.permission.READ_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED

    fun listDeviceCalendars(context: Context): List<DeviceCalendarAccount> {
        if (!hasCalendarPermission(context)) return emptyList()
        val result = mutableListOf<DeviceCalendarAccount>()
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.CALENDAR_COLOR
        )
        try {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                "${CalendarContract.Calendars.VISIBLE} = 1",
                null,
                "${CalendarContract.Calendars.ACCOUNT_NAME} ASC, ${CalendarContract.Calendars.CALENDAR_DISPLAY_NAME} ASC"
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    val name = cursor.getString(1)?.trim().orEmpty().ifBlank { "Lịch #$id" }
                    val account = cursor.getString(2)?.trim().orEmpty()
                    val color = cursor.getInt(3)
                    result.add(DeviceCalendarAccount(id, name, account, color))
                }
            }
        } catch (e: Exception) {
            WatchHubEngine.addLog("Loi doc danh sach lich: ${e.message}")
        }
        return result
    }

    /**
     * Reads concrete event instances (automatically expands recurring events!)
     * from start of today (00:00) through [daysAhead] days ahead.
     */
    fun syncCalendarEvents(
        context: Context,
        daysAhead: Int = 7,
        selectedCalendarIds: Set<Long> = emptySet()
    ): List<SyncedCalendarEvent> {
        if (!hasCalendarPermission(context)) return emptyList()

        val startCal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startMs = startCal.timeInMillis
        val clampedDays = daysAhead.coerceIn(1, 60)
        val endMs = startMs + clampedDays * 24L * 60L * 60L * 1000L

        val calMap = listDeviceCalendars(context).associateBy { it.id }

        val uriBuilder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(uriBuilder, startMs)
        ContentUris.appendId(uriBuilder, endMs)

        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.CALENDAR_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.DESCRIPTION
        )

        val events = mutableListOf<SyncedCalendarEvent>()
        val seen = HashSet<String>()
        try {
            context.contentResolver.query(
                uriBuilder.build(),
                projection,
                null,
                null,
                "${CalendarContract.Instances.BEGIN} ASC"
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val eventId = cursor.getLong(0)
                    val calId = cursor.getLong(1)
                    if (selectedCalendarIds.isNotEmpty() && calId !in selectedCalendarIds) continue

                    val title = cursor.getString(2)?.trim().orEmpty()
                    if (title.isBlank()) continue
                    val begin = cursor.getLong(3)
                    val end = cursor.getLong(4).coerceAtLeast(begin)
                    val allDay = cursor.getInt(5) == 1
                    val location = cursor.getString(6)?.trim().orEmpty()
                    val desc = cursor.getString(7)?.trim().orEmpty()

                    val uniqueId = "cal_${eventId}_$begin"
                    if (!seen.add(uniqueId)) continue

                    events.add(
                        SyncedCalendarEvent(
                            id = uniqueId,
                            calendarId = calId,
                            calendarName = calMap[calId]?.name ?: "Lịch máy",
                            title = title.take(80),
                            startMs = begin,
                            endMs = end,
                            allDay = allDay,
                            location = location.take(60),
                            description = desc.take(240)
                        )
                    )
                    if (events.size >= 80) break
                }
            }
        } catch (e: Exception) {
            WatchHubEngine.addLog("Loi dong bo lich: ${e.message}")
        }
        return events
    }

    /**
     * Reads .md and .txt files from a user-chosen SAF directory (Obsidian / Markor / Syncthing / Notes folder)
     * preserving file modification timestamp as the note's date & time.
     */
    fun syncNotesFromFolderUri(context: Context, treeUriStr: String): List<HubNoteItem> {
        if (treeUriStr.isBlank()) return emptyList()
        val results = mutableListOf<HubNoteItem>()
        try {
            val treeUri = Uri.parse(treeUriStr)
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED
            )
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val childDocId = cursor.getString(0) ?: continue
                    val name = cursor.getString(1) ?: continue
                    val mime = cursor.getString(2) ?: ""
                    val lastMod = cursor.getLong(3).let { if (it > 0L) it else System.currentTimeMillis() }

                    val isText = name.endsWith(".md", true) ||
                        name.endsWith(".txt", true) ||
                        mime.startsWith("text/")
                    if (!isText || mime == DocumentsContract.Document.MIME_TYPE_DIR) continue

                    val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childDocId)
                    val rawText = try {
                        context.contentResolver.openInputStream(fileUri)
                            ?.bufferedReader(Charsets.UTF_8)
                            ?.use { it.readText() }
                            .orEmpty()
                    } catch (_: Exception) {
                        ""
                    }
                    val parsed = parseMarkdownNoteFile(name, rawText, lastMod)
                    if (parsed != null) results.add(parsed)
                    if (results.size >= 50) break
                }
            }
        } catch (e: Exception) {
            WatchHubEngine.addLog("Loi dong bo thu muc ghi chu: ${e.message}")
        }
        return results.sortedByDescending { it.updatedAtMs }
    }

    /** Pure parser for .md/.txt note files — extracts title, body, checklist done state, and timestamp. */
    fun parseMarkdownNoteFile(fileName: String, rawText: String, lastModifiedMs: Long): HubNoteItem? {
        val clean = rawText.trim()
        val baseTitle = fileName.substringBeforeLast(".").trim().ifBlank { "Ghi chú" }
        val lines = clean.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val heading = lines.firstOrNull { it.startsWith("#") }?.trimStart('#', ' ')?.trim()
        val title = (heading?.takeIf { it.isNotBlank() } ?: baseTitle).take(60)
        val bodyLines = if (heading != null) {
            lines.dropWhile { it.startsWith("#") }
        } else {
            lines
        }
        val body = bodyLines.joinToString("\n").take(400)
        val hasOpenTodo = bodyLines.any { it.startsWith("- [ ]") || it.startsWith("* [ ]") }
        val hasDoneTodo = bodyLines.any { it.startsWith("- [x]", true) || it.startsWith("* [x]", true) }
        val allDone = !hasOpenTodo && hasDoneTodo

        return HubNoteItem(
            id = "folder_${fileName.lowercase()}",
            title = title,
            content = body.ifBlank { baseTitle },
            category = "Thư mục",
            pinned = false,
            done = allDone,
            createdAtMs = lastModifiedMs,
            updatedAtMs = lastModifiedMs,
            dueAtMs = 0L,
            source = "folder"
        )
    }

    /** Extracts a note title & content from an Android ACTION_SEND (text/plain) Share intent. */
    fun parseSharedNoteIntent(intent: Intent?): Pair<String, String>? {
        if (intent == null || intent.action != Intent.ACTION_SEND) return null
        val type = intent.type ?: return null
        if (!type.startsWith("text/")) return null
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim().orEmpty()
        if (text.isBlank() && subject.isBlank()) return null

        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val title = when {
            subject.isNotBlank() -> subject.take(60)
            lines.isNotEmpty() -> lines.first().take(60)
            else -> "Ghi chú chia sẻ"
        }
        val body = when {
            subject.isNotBlank() -> text
            lines.size > 1 -> lines.drop(1).joinToString("\n")
            else -> text
        }.take(450)
        return title to body
    }
}
