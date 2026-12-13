package dev.anilbeesetti.nextplayer.core.model

import kotlinx.serialization.Serializable

/**
 * 应用界面配色。色值移植自 mpvRx 的 AppTheme（AGPL-3.0-or-later）。
 * 书籍阅读器使用独立的 ReaderTheme，不受此枚举影响。
 */
@Serializable
enum class AppTheme(
    val primaryLight: Long,
    val primaryDark: Long,
    val secondaryLight: Long,
    val secondaryDark: Long,
    val tertiaryLight: Long,
    val tertiaryDark: Long,
    val backgroundLight: Long,
    val backgroundDark: Long,
    val isDynamic: Boolean = false,
) {
    LAVENDER(
        0xFF7C5AB8, 0xFFCFBCFF,
        0xFF635B70, 0xFFCBC3DA,
        0xFF7E525A, 0xFFF2B8C1,
        0xFFFCF8FF, 0xFF16121A,
    ),
    DYNAMIC(
        0xFF6750A4, 0xFFD0BCFF,
        0xFF625B71, 0xFFCCC2DC,
        0xFF7D5260, 0xFFEFB8C8,
        0xFFFFFBFF, 0xFF1C1B1F,
        isDynamic = true,
    ),
    CATPPUCCIN(
        0xFF4C6B9A, 0xFF9BA8CF,
        0xFFB76B8F, 0xFFD4A5B8,
        0xFFB8763E, 0xFF8AB8A8,
        0xFFEFF1F5, 0xFF1E1E2E,
    ),
    AURORA(
        0xFF0B3FA0, 0xFF5B93FF,
        0xFF5C6B8C, 0xFF9FAEC9,
        0xFF3648A6, 0xFF97A8FF,
        0xFFF3F6FF, 0xFF04070F,
    ),
    CLOUDFLARE(
        0xFFF6821F, 0xFFFFB77C,
        0xFF6B5E4C, 0xFFD6C5AC,
        0xFF855316, 0xFFFABD71,
        0xFFFFFBF7, 0xFF1A1612,
    ),
    COTTON_CANDY(
        0xFFE993C1, 0xFFFFB1D5,
        0xFF70A2C2, 0xFF9ED0EF,
        0xFF9C68AC, 0xFFDEB0E9,
        0xFFFFF8FA, 0xFF1A1418,
    ),
    DOOM(
        0xFFBB2929, 0xFFFF6B6B,
        0xFF6B5353, 0xFFD6BABA,
        0xFF8C4A4A, 0xFFFFB4AB,
        0xFFFFF8F7, 0xFF1A1010,
    ),
    GREEN_APPLE(
        0xFF2E7D32, 0xFF81C784,
        0xFF4A6349, 0xFFB0CFB1,
        0xFF3D7B5F, 0xFF8FD5B7,
        0xFFF6FFF6, 0xFF0F1A0F,
    ),
    GRUVBOX(
        0xFF9D5B3F, 0xFFD89B6A,
        0xFF7A7556, 0xFFB0AE8A,
        0xFF4A7B7C, 0xFF8AAFA8,
        0xFFFBF1C7, 0xFF282828,
    ),
    KANAGAWA(
        0xFF5A7785, 0xFF7E9CD8,
        0xFF8A7A6E, 0xFFDCA561,
        0xFF6A8E7F, 0xFF98BB6C,
        0xFFF2ECBC, 0xFF1F1F28,
    ),
    CLASSIC(
        0xFF794F81, 0xFFE8B5EF,
        0xFF6A596C, 0xFFD6C0D6,
        0xFF82524D, 0xFFF5B7B0,
        0xFFF7F5F8, 0xFF161217,
    ),
    MIDNIGHT(
        0xFF0D47A1, 0xFF90CAF9,
        0xFF455A64, 0xFFB0BEC5,
        0xFF1565C0, 0xFF64B5F6,
        0xFFF5F9FF, 0xFF0D1117,
    ),
    MOCHA(
        0xFF795548, 0xFFBCAAA4,
        0xFF5D4037, 0xFFA1887F,
        0xFF6D4C41, 0xFFD7CCC8,
        0xFFFFF9F5, 0xFF1A1512,
    ),
    STRAWBERRY(
        0xFFD81B60, 0xFFF48FB1,
        0xFF6B4958, 0xFFD6B0C1,
        0xFFC2185B, 0xFFF8BBD9,
        0xFFFFF5F8, 0xFF1A1015,
    ),
    TIDAL(
        0xFF00796B, 0xFF80CBC4,
        0xFF4A635E, 0xFFB0CFC9,
        0xFF00897B, 0xFF4DB6AC,
        0xFFF2FFFD, 0xFF0F1A18,
    ),
    NORD(
        0xFF5E81AC, 0xFF88C0D0,
        0xFF4C566A, 0xFFD8DEE9,
        0xFFB48EAD, 0xFFD8A9C4,
        0xFFECEFF4, 0xFF2E3440,
    ),
    ROSE_PINE(
        0xFF907AA9, 0xFFC4A7E7,
        0xFFB4637A, 0xFFEBBCBA,
        0xFF7A9A8A, 0xFF9CCFD8,
        0xFFFAF4ED, 0xFF232136,
    ),
    TAKO_GREEN(
        0xFF66BB6A, 0xFFA5D6A7,
        0xFF546E7A, 0xFF90A4AE,
        0xFF43A047, 0xFF81C784,
        0xFFF5FFF5, 0xFF121A12,
    ),
    TOKYO_NIGHT(
        0xFF3D5A80, 0xFF7D9BC1,
        0xFF6B5B95, 0xFFA89DC9,
        0xFF4A6B5C, 0xFF8AB4A3,
        0xFFF0F1F5, 0xFF1A1B26,
    ),
    YIN_YANG(
        0xFF424242, 0xFFBDBDBD,
        0xFF616161, 0xFFE0E0E0,
        0xFF757575, 0xFFEEEEEE,
        0xFFFAFAFA, 0xFF121212,
    ),
    YOTSUBA(
        0xFFFF8A65, 0xFFFFAB91,
        0xFF6D5D5B, 0xFFD6C4C2,
        0xFFFF7043, 0xFFFFCCBC,
        0xFFFFF8F5, 0xFF1A1412,
    ),
    SAPPHIRE(
        0xFF1E88E5, 0xFF64B5F6,
        0xFF5C6BC0, 0xFF9FA8DA,
        0xFF0288D1, 0xFF4FC3F7,
        0xFFF3F8FF, 0xFF0D1620,
    ),
    SUNSET(
        0xFFE65100, 0xFFFF9E80,
        0xFFEF6C00, 0xFFFFCC80,
        0xFFF4511E, 0xFFFF8A65,
        0xFFFFF5F0, 0xFF1A120D,
    ),
    OCEAN(
        0xFF006064, 0xFF4DD0E1,
        0xFF00838F, 0xFF80DEEA,
        0xFF0097A7, 0xFF26C6DA,
        0xFFF0FFFF, 0xFF0A1A1C,
    ),
    FOREST(
        0xFF1B5E20, 0xFF66BB6A,
        0xFF33691E, 0xFF9CCC65,
        0xFF2E7D32, 0xFFA5D6A7,
        0xFFF1F8E9, 0xFF0D1A0D,
    ),
    ROSE_GOLD(
        0xFFB76E79, 0xFFE8A9B0,
        0xFFAD8075, 0xFFDDBFB8,
        0xFFD4A5A5, 0xFFF5D5D5,
        0xFFFFF5F5, 0xFF1A1315,
    ),
    VIOLET(
        0xFF6A1B9A, 0xFFCE93D8,
        0xFF7B1FA2, 0xFFE1BEE7,
        0xFF8E24AA, 0xFFBA68C8,
        0xFFFCF5FF, 0xFF150D1A,
    ),
    AMBER(
        0xFFFF8F00, 0xFFFFCA28,
        0xFFFFA000, 0xFFFFD54F,
        0xFFFFB300, 0xFFFFE082,
        0xFFFFFBF0, 0xFF1A1508,
    ),
    CORAL(
        0xFFFF5252, 0xFFFF8A80,
        0xFFFF6E40, 0xFFFFAB91,
        0xFFFF7043, 0xFFFFCCBC,
        0xFFFFF5F5, 0xFF1A1010,
    ),
    SLATE(
        0xFF455A64, 0xFF90A4AE,
        0xFF546E7A, 0xFFB0BEC5,
        0xFF607D8B, 0xFFCFD8DC,
        0xFFF5F7F8, 0xFF151A1C,
    ),
    DRACULA(
        0xFF6272A4, 0xFFBD93F9,
        0xFF44475A, 0xFFFF79C6,
        0xFF50FA7B, 0xFF8BE9FD,
        0xFFF8F8F2, 0xFF282A36,
    ),
    MONOCHROME(
        0xFF212121, 0xFFE0E0E0,
        0xFF424242, 0xFFBDBDBD,
        0xFF616161, 0xFF9E9E9E,
        0xFFFFFFFF, 0xFF0A0A0A,
    ),
}
