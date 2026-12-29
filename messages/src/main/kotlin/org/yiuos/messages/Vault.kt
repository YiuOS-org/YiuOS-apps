package org.yiuos.messages

import org.yiuos.shared.LockedFile

/** Locks the file with all messages. */
object Vault : LockedFile("YIUMSG1")
