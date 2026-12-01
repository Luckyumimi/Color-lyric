package shop.terramoor.github.io.settings

internal const val MAX_NATIVE_MEDIA_PACKAGES = 32
internal const val MAX_ANDROID_PACKAGE_LENGTH = 255
internal const val MAX_NATIVE_MEDIA_INPUT_LENGTH = MAX_NATIVE_MEDIA_PACKAGES * (MAX_ANDROID_PACKAGE_LENGTH + 2)
private val nativeMediaPackageSeparator = Regex("[\\s,，;；]+")
private val androidPackageName = Regex("[a-zA-Z][a-zA-Z0-9_]*(?:[.][a-zA-Z][a-zA-Z0-9_]*)+")

internal fun isNativeMediaPackageName(value: String): Boolean =
    value.length <= MAX_ANDROID_PACKAGE_LENGTH && androidPackageName.matches(value)

internal fun parseNativeMediaPackageInput(input: String): Set<String>? {
    if (input.length > MAX_NATIVE_MEDIA_INPUT_LENGTH) return null
    val packages = input.splitToSequence(nativeMediaPackageSeparator)
        .filter(String::isNotBlank)
        .toSet()
    return packages.takeIf { it.all(::isNativeMediaPackageName) }
}

internal fun decodeNativeMediaPackages(value: String?): Set<String> = value.orEmpty().splitToSequence(',')
    .map(String::trim)
    .filter(::isNativeMediaPackageName)
    .distinct()
    .take(MAX_NATIVE_MEDIA_PACKAGES)
    .toSet()
