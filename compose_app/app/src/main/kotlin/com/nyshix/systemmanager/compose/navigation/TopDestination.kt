package com.nyshix.systemmanager.compose.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.ui.graphics.vector.ImageVector

/** The five destinations of the adaptive navigation bar/rail. */
enum class TopDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
) {
    Home("home", "Trang chủ", Icons.Outlined.Home, Icons.Filled.Home),
    Connection("connection", "Kết nối", Icons.Outlined.Link, Icons.Filled.Link),
    Permissions("permissions", "Quyền hạn", Icons.Outlined.VerifiedUser, Icons.Filled.VerifiedUser),
    Apps("apps", "Ứng dụng", Icons.Outlined.Apps, Icons.Filled.Apps),
    Labs("labs", "Công cụ", Icons.Outlined.Build, Icons.Filled.Build),
}
