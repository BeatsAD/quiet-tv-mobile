package home.quiet.mobile.data

import androidx.core.content.FileProvider

/** Distinct component names are required for distinct authority/path policies. */
class ApkFileProvider : FileProvider()
class QrFileProvider : FileProvider()
class PersonalMediaProvider : FileProvider()
