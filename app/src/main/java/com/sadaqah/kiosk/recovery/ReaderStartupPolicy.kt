package com.sadaqah.kiosk.recovery

/**
 * @notice Whether the first login after an app start opens SumUp's card reader page.
 * @dev The page keeps the kiosk unpinned until the reader connects (up to 10 min), so it only
 *  opens when there is no paired reader to wake. [hasSavedReader] is null when SumUp could not
 *  answer; then the page opens as before, so pairing is never blocked.
 */
object ReaderStartupPolicy {
    fun openReaderPage(hasSavedReader: Boolean?): Boolean = hasSavedReader != true
}
