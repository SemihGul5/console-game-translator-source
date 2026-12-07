package com.abrebostudio.consolegametranslator

/** iOS reads a backup line by Android's rules, written out in [strictBackupFields] (held to Gson by a JVM test). */
internal actual fun backupFields(line: String): Map<String, Any> = strictBackupFields(line)
