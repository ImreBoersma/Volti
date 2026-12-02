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

/** Why a score couldn't be shown, in the reader. */
fun readerProblemText(res: Resources, problem: ReaderState.Problem): String = res.getString(
    when (problem) {
        ReaderState.Problem.PasswordProtected -> R.string.pdf_password_protected
        ReaderState.Problem.TooSlow -> R.string.pdf_too_slow
        ReaderState.Problem.Unreadable -> R.string.pdf_unreadable
    },
)

/** Why my marks can't be saved: what I draw now is gone when the part closes. */
fun markProblemText(res: Resources, problem: MarkProblem, device: Device): String = res.getString(
    when (problem) {
        MarkProblem.Full -> device.pick(
            R.string.marks_full_tablet,
            R.string.marks_full_phone,
            R.string.marks_full_device,
        )

        MarkProblem.Unwritable -> R.string.marks_unwritable
    },
)
