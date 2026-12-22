package nl.imreboersma.volti.ui

import android.content.res.Resources
import nl.imreboersma.volti.R
import nl.imreboersma.volti.annotate.MarkProblem
import nl.imreboersma.volti.drive.BYTES_PER_MB
import nl.imreboersma.volti.drive.DRIVE_WALK_LIMIT
import nl.imreboersma.volti.drive.DriveProblem
import nl.imreboersma.volti.drive.ImportProgress
import nl.imreboersma.volti.drive.ImportStep
import nl.imreboersma.volti.drive.MAX_PDF_BYTES
import nl.imreboersma.volti.drive.Rejection
import nl.imreboersma.volti.drive.SyncState
import nl.imreboersma.volti.setlist.Skip
import nl.imreboersma.volti.setlist.SkipReason
import nl.imreboersma.volti.ui.components.inSentence
import java.text.NumberFormat

private const val MINUTES_PER_HOUR = 60
private const val MINUTES_PER_DAY = 24 * MINUTES_PER_HOUR

/**
 * "Synced just now", "Synced 5 min ago", "Synced 2 hours ago", "Synced 3 days ago". With a full stop as a [sentence]
 * after a problem, and without a full stop as a label.
 */
fun synced(res: Resources, time: Long, now: Long, sentence: Boolean): String {
    val minutes = (now - time).coerceAtLeast(0) / 60_000
    fun plural(id: Int, n: Long) = res.getQuantityString(id, n.toInt(), count(res, n.toInt()))
    return when {
        minutes < 1 -> res.getString(if (sentence) R.string.synced_just_now_sentence else R.string.synced_just_now)

        minutes < MINUTES_PER_HOUR -> plural(
            if (sentence) R.plurals.synced_minutes_ago_sentence else R.plurals.synced_minutes_ago,
            minutes,
        )

        minutes < MINUTES_PER_DAY -> plural(
            if (sentence) R.plurals.synced_hours_ago_sentence else R.plurals.synced_hours_ago,
            minutes / MINUTES_PER_HOUR,
        )

        else -> plural(
            if (sentence) R.plurals.synced_days_ago_sentence else R.plurals.synced_days_ago,
            minutes / MINUTES_PER_DAY,
        )
    }
}

/**
 * What the sync does now, or how fresh the copy on the tablet is. When the sync cannot reach Drive, the copy here still
 * works. Say from when it is.
 */
fun syncText(res: Resources, state: SyncState, lastSynced: Long?, now: Long): String = when (state) {
    SyncState.Listing -> res.getString(R.string.sync_checking)

    // Checked. It waits for the checks of the other ensembles before its downloads start.
    is SyncState.Downloading -> if (state.now == null) {
        res.getQuantityString(R.plurals.sync_to_download, state.total, count(res, state.total))
    } else {
        res.getString(R.string.sync_downloading, count(res, state.done + 1), count(res, state.total))
    }

    is SyncState.Done -> doneText(res, state)

    SyncState.Idle -> if (lastSynced == null) {
        res.getString(
            R.string.sync_not_yet,
        )
    } else {
        synced(res, lastSynced, now, sentence = false)
    }

    // Two sentences: what went wrong, then how fresh the copy here is.
    is SyncState.Failed -> syncProblemText(res, state.problem) + " " + when (lastSynced) {
        null -> res.getString(R.string.sync_nothing_yet_sentence)
        else -> synced(res, lastSynced, now, sentence = true)
    }
}

/**
 * A finished sync: up to date, and what it could not download or reach (a folder too big to list completely), or what
 * waits for Wi-Fi. Parts that are left out count more than parts that wait.
 */
private fun doneText(res: Resources, state: SyncState.Done): String = when {
    state.noSpace -> res.getQuantityString(R.plurals.sync_up_to_date_no_space, state.failed, count(res, state.failed))

    state.failed > 0 && state.stopped -> res.getQuantityString(
        R.plurals.sync_up_to_date_failed_stopped,
        state.failed,
        count(res, state.failed),
        count(res, DRIVE_WALK_LIMIT),
    )

    state.failed > 0 -> res.getQuantityString(R.plurals.sync_up_to_date_failed, state.failed, count(res, state.failed))

    state.stopped -> res.getString(R.string.sync_up_to_date_stopped, count(res, DRIVE_WALK_LIMIT))

    state.waiting > 0 -> res.getQuantityString(
        R.plurals.sync_up_to_date_waiting,
        state.waiting,
        count(res, state.waiting),
    )

    else -> res.getString(R.string.sync_up_to_date)
}

/** What went wrong in the sync of an ensemble, in the terms of the musician. One wording for each situation. */
fun syncProblemText(res: Resources, problem: DriveProblem): String = when (problem) {
    DriveProblem.Unreachable -> res.getString(R.string.drive_unreachable)

    DriveProblem.SignedOut -> res.getString(R.string.drive_signed_out)

    DriveProblem.NotShared -> res.getString(R.string.drive_not_shared)

    DriveProblem.NotAFolder -> res.getString(R.string.drive_not_a_folder)

    is DriveProblem.DriveError -> res.getString(R.string.drive_error, problem.status)

    // Not from a sync, which handles folders. The wording is for a file.
    DriveProblem.FileGone, DriveProblem.ImportGone, DriveProblem.WaitsForWifi, is DriveProblem.Rejected ->
        fileProblemText(res, problem)
}

/** Why Volti could not open a file that I tapped (or that a setlist reached). */
fun fileProblemText(res: Resources, problem: DriveProblem): String = when (problem) {
    DriveProblem.Unreachable -> res.getString(R.string.file_unreachable)

    DriveProblem.SignedOut -> res.getString(R.string.drive_signed_out)

    DriveProblem.FileGone -> res.getString(R.string.file_gone)

    DriveProblem.ImportGone -> res.getString(R.string.file_import_gone)

    DriveProblem.WaitsForWifi -> res.getString(R.string.file_waits_for_wifi)

    is DriveProblem.DriveError -> res.getString(R.string.drive_error, problem.status)

    is DriveProblem.Rejected -> when (problem.reason) {
        Rejection.NoSpace -> res.getString(R.string.file_no_space)
        Rejection.TooLarge -> res.getString(R.string.file_too_large, count(res, (MAX_PDF_BYTES / BYTES_PER_MB).toInt()))
        Rejection.NotAPdf -> res.getString(R.string.file_not_a_pdf)
        Rejection.WrongChecksum, Rejection.Unreadable -> res.getString(R.string.file_damaged)
    }

    DriveProblem.NotShared, DriveProblem.NotAFolder -> syncProblemText(res, problem)
}

/**
 * A setlist piece that Volti skipped, said in the reader when another piece shows. It says which piece, then why. It
 * uses "It", not "this part", and gives me nothing to do during a concert.
 */
fun skippedText(res: Resources, skip: Skip): String {
    val which = if (skip.name == null) {
        res.getString(
            R.string.skipped_unnamed,
        )
    } else {
        res.getString(R.string.skipped_named, skip.name)
    }
    val why = when (skip.why) {
        SkipReason.Unreachable -> res.getString(R.string.skipped_unreachable)
        SkipReason.SignedOut -> res.getString(R.string.skipped_signed_out)
        SkipReason.Gone -> res.getString(R.string.skipped_gone)
        SkipReason.ImportGone -> res.getString(R.string.skipped_import_gone)
        SkipReason.DriveError -> res.getString(R.string.skipped_drive_error, skip.status)
        SkipReason.NotDownloaded -> res.getString(R.string.skipped_not_downloaded)
        SkipReason.WaitsForWifi -> res.getString(R.string.skipped_waits_for_wifi)
        SkipReason.NoSpace -> res.getString(R.string.skipped_no_space)
        SkipReason.TooSlow -> res.getString(R.string.skipped_too_long)
        SkipReason.NotOpened -> res.getString(R.string.skipped_not_opened)
        SkipReason.NoPart -> res.getString(R.string.skipped_no_part)
    }
    return "$which $why" // Two sentences.
}

/** "Copying 12 of 1,300…"; "Copying…" when the total is not known yet (0). */
fun importProgressText(res: Resources, progress: ImportProgress): String = when {
    progress.total == 0 && progress.step == ImportStep.Copying -> res.getString(R.string.copying)

    progress.total == 0 -> res.getString(R.string.importing)

    progress.step == ImportStep.Copying -> res.getString(
        R.string.import_copying,
        count(res, progress.done + 1),
        count(res, progress.total),
    )

    else -> res.getString(R.string.import_importing, count(res, progress.done + 1), count(res, progress.total))
}

/**
 * For each PDF that an import could not accept, why, in my terms, with one sentence each. Volti says a full device
 * once, with how many PDFs did not fit.
 */
fun notImportedText(res: Resources, problems: List<Pair<String, Rejection>>, device: Device): String {
    val (full, other) = problems.partition { it.second == Rejection.NoSpace }
    val fullText = when (full.size) {
        0 -> null

        1 -> notImportedLine(res, full[0], device)

        else -> res.getQuantityString(
            when (device) {
                Device.Tablet -> R.plurals.not_imported_many_no_space_tablet
                Device.Phone -> R.plurals.not_imported_many_no_space_phone
                Device.Other -> R.plurals.not_imported_many_no_space_device
            },
            full.size,
            count(res, full.size),
        )
    }
    return (other.map { notImportedLine(res, it, device) } + listOfNotNull(fullText)).joinToString("\n")
}

private fun notImportedLine(res: Resources, problem: Pair<String, Rejection>, device: Device): String {
    val (raw, why) = problem
    val name = inSentence(raw)
    return when (why) {
        Rejection.TooLarge -> res.getString(
            R.string.not_imported_too_large,
            name,
            count(res, (MAX_PDF_BYTES / BYTES_PER_MB).toInt()),
        )

        Rejection.NotAPdf, Rejection.WrongChecksum -> res.getString(R.string.not_imported_not_a_pdf, name)

        Rejection.NoSpace -> res.getString(
            device.pick(
                R.string.not_imported_no_space_tablet,
                R.string.not_imported_no_space_phone,
                R.string.not_imported_no_space_device,
            ),
            name,
        )

        Rejection.Unreadable -> res.getString(R.string.not_imported_unreadable, name)
    }
}

/** A count as messages.md writes numbers: digits, thousands in the language's format ("1,300", "1.300"). */
fun count(res: Resources, n: Int): String = NumberFormat.getIntegerInstance(res.configuration.locales[0]).format(n)
