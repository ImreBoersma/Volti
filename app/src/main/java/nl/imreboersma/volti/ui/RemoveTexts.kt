package nl.imreboersma.volti.ui

import android.content.res.Resources
import nl.imreboersma.volti.R

/** The delete of an imported part. The part, its places in setlists and my marks on it go for good. */
fun deleteImportedText(res: Resources, device: Device): String = res.getString(
    device.pick(
        R.string.delete_imported_text_tablet,
        R.string.delete_imported_text_phone,
        R.string.delete_imported_text_device,
    ),
)

/**
 * The removal of an ensemble: what goes, and what stays to come back. Marks on its Drive parts come back with the
 * folder ([hasFolder]). Imported parts cannot, so the text names them too when it has any, or has no folder at all.
 */
fun removeEnsembleText(res: Resources, hasFolder: Boolean, hasImports: Boolean, device: Device): String = listOfNotNull(
    res.getString(
        device.pick(
            R.string.remove_ensemble_text_tablet,
            R.string.remove_ensemble_text_phone,
            R.string.remove_ensemble_text_device,
        ),
    ).takeIf { hasFolder },
    res.getString(
        device.pick(
            R.string.remove_imports_text_tablet,
            R.string.remove_imports_text_phone,
            R.string.remove_imports_text_device,
        ),
    ).takeIf { hasImports || !hasFolder },
).joinToString("\n\n")
