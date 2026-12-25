package com.sadaqah.kiosk.recovery

/** Whether the automatic Wi-Fi repairs may touch the radio right now. */
object WifiHeal {
    /** An operator in the Wi-Fi panel is choosing a network; toggling the radio or
     *  switching to a saved one would undo that under their hands. */
    fun shouldAct(online: Boolean, operatorInPanel: Boolean): Boolean = !online && !operatorInPanel
}
