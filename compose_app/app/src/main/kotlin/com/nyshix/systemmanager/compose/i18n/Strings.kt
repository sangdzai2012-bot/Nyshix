package com.nyshix.systemmanager.compose.i18n

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nyshix.app.core.AppLanguage

/**
 * In-app translation.
 *
 * The screens are written in Vietnamese. [tr] takes that Vietnamese text and, when the
 * selected language is English, looks it up in [ENGLISH]. Vietnamese is the source
 * language, so it needs no table: the text is returned unchanged.
 *
 * Keys that contain values ("UID: % • Phiên bản: %") use `%` for each value. The
 * English text must hold the same number of `%` marks.
 */
object Strings {
    var language by mutableStateOf(AppLanguage.VIETNAMESE)

    fun translate(text: String): String {
        if (language == AppLanguage.VIETNAMESE) return text
        ENGLISH[text]?.let { return it }
        return translatePattern(text) ?: text
    }

    private fun translatePattern(text: String): String? {
        for ((key, value) in PATTERNS) {
            matchPattern(text, key, value)?.let { return it }
        }
        return null
    }
}

/** Translates one Vietnamese UI text to the selected language. */
fun tr(text: String): String = Strings.translate(text)

private fun matchPattern(text: String, key: String, value: String): String? {
    val keyParts = key.split('%')
    val valueParts = value.split('%')
    if (keyParts.size != valueParts.size || keyParts.size < 2) return null

    val startsWith = keyParts.first()
    if (!text.startsWith(startsWith)) return null

    val captures = ArrayList<String>(keyParts.size - 1)
    var pos = startsWith.length
    for (index in 1 until keyParts.size) {
        val part = keyParts[index]
        if (part.isEmpty()) {
            captures += ""
            continue
        }
        val found = text.indexOf(part, pos)
        if (found < 0) return null
        if (index == keyParts.lastIndex && found + part.length != text.length) return null
        captures += text.substring(pos, found)
        pos = found + part.length
    }
    if (pos != text.length) return null

    val out = StringBuilder(valueParts.first())
    captures.forEachIndexed { index, capture ->
        out.append(capture)
        out.append(valueParts[index + 1])
    }
    return out.toString()
}

// Only the entries with a value placeholder are tried as patterns, and only after an
// exact match failed. Lazy, because ENGLISH is declared below.
private val PATTERNS: Map<String, String> by lazy { ENGLISH.filterKeys { it.contains('%') } }

private val ENGLISH: Map<String, String> = mapOf(
    " dùng quyền hệ thống?" to " use system permission?",
    "% thành công" to "% succeeded",
    "% thất bại (mã lỗi %%)" to "% failed (error code %%)",
    "% ứng dụng" to "% apps",
    "(Tiến trình kết thúc với mã thoát %)" to "(Process exited with code %)",
    "(Đã hủy lệnh nguy hiểm)" to "(Dangerous command cancelled)",
    "1. Bật Gỡ lỗi USB trên điện thoại rồi cắm cáp vào máy tính." to
        "1. Turn on USB debugging on the phone, then plug the cable into the computer.",
    "1. Mở Tùy chọn nhà phát triển > Gỡ lỗi qua Wi-Fi\n" to
        "1. Open Developer options > Wireless debugging\n",
    "2. Chạy lệnh này trên máy tính:" to "2. Run this command on the computer:",
    "2. Chọn \"Ghép nối thiết bị bằng mã ghép nối\"\n" to
        "2. Pick \"Pair device with pairing code\"\n",
    "3. Nhập mã 6 chữ số và số cổng hiển thị trên màn hình:" to
        "3. Enter the 6-digit code and the port shown on the screen:",
    "3. Nhấn \"Kiểm tra\". Nyshix sẽ chờ starter tối đa 2 phút." to
        "3. Tap \"Check\". Nyshix waits for the starter for up to 2 minutes.",
    "AppOps, DPI, Nguồn" to "AppOps, DPI, Power",
    "Biết ngay server đang chạy hay dừng." to "See at once if the server runs or stops.",
    "Bo mạch (Board)" to "Board",
    "Buộc dừng" to "Force stop",
    "Buộc dừng %" to "Force stop %",
    "Bản vá bảo mật" to "Security patch",
    "Bản vá bảo mật: %" to "Security patch: %",
    "Bảo mật & An toàn" to "Security & Safety",
    "Bật thông báo" to "Turn on notifications",
    "Bật thông báo ghép nối" to "Turn on pairing notifications",
    "Bật thông báo ghép nối bên dưới." to "Turn on pairing notifications below.",
    "Bắt đầu Server" to "Start server",
    "Bắt đầu sử dụng" to "Get started",
    "Bộ công cụ quản lý hệ thống Android qua Shizuku, ADB và Root." to
        "Android system toolkit through Shizuku, ADB and Root.",
    "Bộ nhớ & Pin" to "Memory & Battery",
    "Chi tiết" to "Details",
    "Cho phép " to "Allow ",
    "Chào mừng đến Nyshix" to "Welcome to Nyshix",
    "Chưa cài" to "Not installed",
    "Chưa có ứng dụng nào yêu cầu quyền" to "No app has requested permission yet",
    "Chưa cấp" to "Not granted",
    "Chưa ghép nối thiết bị" to "No device paired yet",
    "Chưa kích hoạt" to "Not active",
    "Chạy lệnh" to "Run command",
    "Chạy lệnh shell tương tác kèm lịch sử và kiểm tra an toàn" to
        "Run interactive shell commands with history and safety checks",
    "Chẩn đoán máy" to "Device diagnostics",
    "Chẩn đoán thiết bị" to "Device diagnostics",
    "Chế độ Root (Magisk / KernelSU / APatch)" to "Root mode (Magisk / KernelSU / APatch)",
    "Chế độ giao diện" to "Appearance mode",
    "Chỉ app bạn chọn mới được phép." to "Only the apps you choose are allowed.",
    "Chỉ lần này" to "Just once",
    "Chọn phương thức và ghép nối để bắt đầu" to "Pick a method and pair to start",
    "Chờ duyệt" to "Pending",
    "Chờ duyệt (%)" to "Pending (%)",
    "Cài đặt" to "Settings",
    "Các ứng dụng sử dụng API Nyshix / Shizuku" to "Apps that use the Nyshix / Shizuku API",
    "Có binary su" to "su binary found",
    "Công cụ" to "Tools",
    "Công cụ Labs" to "Labs",
    "Công cụ hệ thống" to "System tools",
    "Cấp quyền" to "Grant",
    "Cấp quyền có kiểm soát" to "Controlled permissions",
    "Cần ghép nối" to "Pairing needed",
    "Cần ghép nối Wireless Debugging hoặc chạy qua USB ADB" to
        "Pair Wireless debugging or run through USB ADB",
    "Cập nhật trạng thái" to "Refresh status",
    "Kiểm tra cập nhật" to "Check for updates",
    "Đang kiểm tra…" to "Checking…",
    "Có bản cập nhật mới. Chạm để tải." to "A newer version is out. Tap to download.",
    "Có bản cập nhật mới." to "A newer version is out.",
    "Chạm để tải & cài." to "Tap to download & install.",
    "Đang tải bản mới…" to "Downloading the new version…",
    "Đang cài đặt bản mới…" to "Installing the new version…",
    "Đã cài bản mới. Ứng dụng sẽ tự khởi động lại." to
        "New version installed. The app will restart.",
    "Đang mở bộ cài hệ thống. Hãy bấm Cài đặt." to
        "Opening the system installer. Tap Install.",
    "Không tải được bản mới. Xem lại kết nối mạng." to
        "Could not download the new version. Check your network connection.",
    "Bản phát hành không có file APK." to "The release has no APK file.",
    "Không mở được bộ cài." to "Could not open the installer.",
    "Gỡ cài đặt" to "Uninstall",
    "Gỡ cài đặt %" to "Uninstall %",
    "Gỡ cài đặt ứng dụng" to "Uninstall app",
    "Ứng dụng % (%) sẽ bị gỡ khỏi thiết bị. " to
        "App % (%) will be removed from the device. ",
    "Chạm để tìm bản mới trên GitHub" to "Tap to look for a new version on GitHub",
    "Không kiểm tra được. Xem lại kết nối mạng." to "Could not check. Look at your network connection.",
    "Bạn đang dùng bản mới nhất." to "You have the newest version.",
    "Cổng ghép nối (VD: 37123)" to "Pairing port (e.g. 37123)",
    "DPI màn hình (VD: 400, 480)" to "Screen DPI (e.g. 400, 480)",
    "Dành cho thiết bị đã Root: chạy trực tiếp với UID 0" to
        "For rooted devices: run directly with UID 0",
    "Dừng Server" to "Stop server",
    "Ghép nối" to "Pair",
    "Ghép nối Wi-Fi" to "Wi-Fi pairing",
    "Ghép nối Wireless Debugging" to "Wireless debugging pairing",
    "Ghép nối ngay" to "Pair now",
    "Ghép nối nhanh qua thanh thông báo" to "Quick pairing from the notification",
    "Ghép nối thất bại. Kiểm tra lại mã và cổng." to "Pairing failed. Check the code and port.",
    "Giao diện & Material You" to "Appearance & Material You",
    "Giám sát Server (Watchdog)" to "Server watchdog",
    "Giấy phép mã nguồn mở" to "Open-source licenses",
    "Gói phụ (cho app khác)" to "Companion package (for other apps)",
    "Hai quyền dưới đây giúp Nyshix chạy ổn định. Bạn có thể đổi lại bất cứ lúc nào trong phần Cài đặt của máy." to
        "These two permissions keep Nyshix stable. You can change them anytime in the device Settings.",
    "Hiện tiến trình ghép nối và trạng thái server đang chạy." to
        "Shows the pairing progress and the running server state.",
    "Hoàn tất" to "Done",
    "Hoàn tất ghép nối Wi-Fi, chạy qua USB ADB hoặc dùng Root để kích hoạt." to
        "Finish Wi-Fi pairing, run through USB ADB or use Root to activate.",
    "Hoặc kết nối thủ công qua IP & Port" to "Or connect manually by IP & port",
    "Hướng dẫn USB" to "USB guide",
    "Hệ thống" to "System",
    "Hệ điều hành & Bảo mật" to "OS & Security",
    "Hỏi lại trước khi chạy lệnh có nguy cơ thay đổi hệ thống" to
        "Ask before running commands that could change the system",
    "Hủy" to "Cancel",
    "Không có dữ liệu AppOps." to "No AppOps data.",
    "Không ghi được file khởi động USB ADB." to "Could not write the USB ADB start file.",
    "Không kết nối được tới %:%." to "Could not connect to %:%.",
    "Không mở được bộ cài: %" to "Could not open the installer: %",
    "Không thấy binary su" to "No su binary",
    "Không thể cập nhật quyền. Kiểm tra server Shizuku rồi thử lại." to
        "Could not update permissions. Check the server, then try again.",
    "Không thể khởi chạy Server" to "Could not start the server",
    "Không thể khởi động Server." to "Could not start the server.",
    "Không thực hiện được. Thiết bị không cấp su hoặc lệnh bị từ chối." to
        "Failed. The device did not grant su or the command was denied.",
    "Không tìm thấy ứng dụng phù hợp" to "No matching app",
    "Không tải được danh sách ứng dụng" to "Could not load the app list",
    "Không đặt lại được. Lệnh wm density cần quyền root." to
        "Could not reset. The wm density command needs root.",
    "Không đọc được" to "Unreadable",
    "Không đổi được DPI. Lệnh wm density cần quyền root." to
        "Could not change the DPI. The wm density command needs root.",
    "Khởi động & Vòng đời" to "Startup & lifecycle",
    "Khởi động bằng Root (su)" to "Start with Root (su)",
    "Khởi động daemon nền sau khi thiết bị khởi động lại" to
        "Start the background daemon after the device reboots",
    "Khởi động lại" to "Restart",
    "Khởi động lại máy, vào chế độ Recovery hoặc Bootloader" to
        "Reboot the device, or enter Recovery or Bootloader",
    "Khởi động lại thiết bị" to "Reboot the device",
    "Khởi động lại thất bại." to "Restart failed.",
    "Khởi động qua USB ADB" to "Start through USB ADB",
    "Khởi động trực tiếp trên máy không cần cáp USB" to
        "Start on the device without a USB cable",
    "Khởi tạo lõi hệ thống" to "Starting the system core",
    "Kiến trúc" to "Architecture",
    "Kiến trúc CPU (ABI)" to "CPU architecture (ABI)",
    "Kiểm tra" to "Check",
    "Kiểm tra quyền hoặc kết nối bên dưới" to "Check the permission or connection below",
    "Kiểm tra và điều chỉnh quyền vận hành chi tiết (AppOps) của ứng dụng Android." to
        "Inspect and change detailed AppOps permissions of Android apps.",
    "Kiểm tra và đặt lại quyền vận hành chi tiết theo gói" to
        "Inspect and reset detailed AppOps per package",
    "Kéo thanh thông báo xuống và nhập mã 6 số." to
        "Pull down the notification shade and enter the 6-digit code.",
    "Kích hoạt %" to "Enable %",
    "Kích hoạt lại" to "Enable again",
    "Kết nối" to "Connection",
    "Kết nối & Ghép nối" to "Connection & Pairing",
    "Kết nối & Khởi động" to "Connection & Startup",
    "Kết nối điện thoại với máy tính qua cáp USB (bật USB Debugging), sau đó chạy lệnh sau trên terminal máy tính:" to
        "Connect the phone to the computer with a USB cable (USB debugging on), then run this command in the computer terminal:",
    "Loại" to "Type",
    "Luôn cho phép" to "Always allow",
    "Làm mới" to "Refresh",
    "Lần đầu khởi động có thể mất vài giây." to "The first start can take a few seconds.",
    "Lập chỉ mục ứng dụng đã cài" to "Indexing installed apps",
    "Lệnh ADB máy tính" to "Computer ADB command",
    "Lệnh nguy hiểm" to "Dangerous command",
    "Lệnh này có thể xóa dữ liệu hoặc khởi động lại vào chế độ đặc biệt:\n\n%" to
        "This command may delete data or reboot into a special mode:\n\n%",
    "Lỗi khởi động" to "Startup error",
    "Màu động Material 3" to "Material 3 dynamic color",
    "Mã ghép nối (6 số)" to "Pairing code (6 digits)",
    "Mật độ hiển thị (DPI)" to "Display density (DPI)",
    "Mặc định" to "Default",
    "Mức pin" to "Battery level",
    "Ngôn ngữ" to "Language",
    "Ngôn ngữ hiển thị" to "Display language",
    "Nhà sản xuất" to "Manufacturer",
    "Nhà sản xuất: %" to "Manufacturer: %",
    "Nhập lệnh shell hoặc chọn gợi ý phía trên để chạy" to
        "Type a shell command or pick a suggestion above to run",
    "Nhập lệnh shell..." to "Type a shell command...",
    "Nhập mã ghép nối" to "Enter the pairing code",
    "Nyshix Server đang dừng" to "Nyshix Server is stopped",
    "Nyshix Server đang hoạt động" to "Nyshix Server is running",
    "Nyshix chạy server Shizuku ngay trong máy. Cấp quyền ở đây để ứng dụng dùng được API hệ thống qua Shizuku (cần bật Server trước)." to
        "Nyshix runs the Shizuku server on this device. Grant permission here so apps can use the system API through Shizuku (the server must run first).",
    "Nyshix sử dụng các thành phần mã nguồn mở sau:" to "Nyshix uses these open-source components:",
    "Phiên bản" to "Version",
    "Phiên bản 3.0.0 • Rust Core + Compose M3" to "Version 3.0.0 • Rust Core + Compose M3",
    "Phiên bản Android" to "Android version",
    "Phiên bản Core" to "Core version",
    "Phương thức khởi động" to "Start method",
    "Phần cứng & Thiết bị" to "Hardware & Device",
    "Qua server Shizuku của Nyshix, ứng dụng này đọc và sửa được dữ liệu " to
        "Through the Nyshix Shizuku server, this app can read and change ",
    "Quay lại" to "Back",
    "Quyền Shizuku" to "Shizuku permission",
    "Quyền hạn" to "Permissions",
    "Quản lý quyền" to "Permission manager",
    "RAM khả dụng" to "Available RAM",
    "Sao chép" to "Copy",
    "Sao chép báo cáo" to "Copy report",
    "Sao chép lệnh" to "Copy command",
    "Server chưa khởi động — lệnh đang chạy ở quyền ứng dụng thường." to
        "Server is not running — commands run with normal app rights.",
    "Sáng" to "Light",
    "Sẵn sàng cấp quyền & thực thi lệnh hệ thống" to
        "Ready to grant permissions and run system commands",
    "Terminal tương tác" to "Interactive terminal",
    "Thao tác nhanh" to "Quick actions",
    "Thao tác này không thể hoàn tác." to "This action cannot be undone.",
    "Thao tác này sẽ %. Cần quyền root (su) và chỉ thành công khi hệ thống chấp nhận lệnh." to
        "This action will %. It needs root (su) and only works if the system accepts the command.",
    "Thao tác nâng cao (cần Shell/Root)" to "Advanced actions (Shell/Root needed)",
    "Thay đổi mật độ điểm ảnh màn hình qua lệnh wm density." to
        "Change the screen pixel density with the wm density command.",
    "Theo dõi trạng thái tiến trình và Binder định kỳ" to
        "Check the process and Binder state at intervals",
    "Thiết bị chưa ghép nối ADB" to "No ADB-paired device",
    "Thiết lập nhanh" to "Quick setup",
    "Thu hồi quyền" to "Revoke",
    "Thông báo" to "Notifications",
    "Thông tin & Chẩn đoán hệ thống" to "System info & diagnostics",
    "Thông tin Nyshix" to "About Nyshix",
    "Thương hiệu" to "Brand",
    "Thương hiệu: %" to "Brand: %",
    "Thời gian chạy" to "Uptime",
    "Thử lại" to "Retry",
    "Thực hiện" to "Apply",
    "Tiếp tục" to "Continue",
    "Toàn bộ dữ liệu của % (%) sẽ bị xóa. " to "All data of % (%) will be deleted. ",
    "Truy cập nhanh cấu hình ADB và công cụ hệ thống" to
        "Quick access to ADB setup and system tools",
    "Trạng thái Root" to "Root status",
    "Trạng thái rõ ràng" to "Clear status",
    "Trạng thái sạc" to "Charging state",
    "Tên package không hợp lệ." to "Invalid package name.",
    "Tìm theo tên hoặc package..." to "Search by name or package...",
    "Tìm ứng dụng đã cài..." to "Search installed apps...",
    "Tùy chỉnh DPI màn hình hoặc khôi phục thông số gốc" to
        "Set the screen DPI or restore the original value",
    "Tùy chọn nhà phát triển" to "Developer options",
    "Tương thích Android 7.0 – 15+" to "Works with Android 7.0 – 15+",
    "Tạo lệnh USB" to "Create USB command",
    "Tải & cài gói phụ" to "Download & install companion",
    "Ẩn ứng dụng" to "Hide app",
    "Bỏ ẩn" to "Unhide",
    "Tất cả (%)" to "All (%)",
    "Tắt tối ưu hoá pin" to "Turn off battery optimisation",
    "Tắt tối ưu hoá để Android không dừng tiến trình nền của Nyshix." to
        "Turn off optimisation so Android does not stop the Nyshix background process.",
    "Tiếng Việt" to "Vietnamese",
    "Tối" to "Dark",
    "Tối ưu hoá pin" to "Battery optimisation",
    "Tổng RAM" to "Total RAM",
    "Tổng quan quyền hạn" to "Permission overview",
    "Từ chối" to "Deny",
    "Từ chối (%)" to "Denied (%)",
    "Tự khởi chạy khi mở máy" to "Start on boot",
    "UID tiến trình" to "Process UID",
    "UID: % • Phiên bản: %" to "UID: % • Version: %",
    "UID: % • Phương thức: %" to "UID: % • Method: %",
    "USB ADB (máy tính)" to "USB ADB (computer)",
    "USB Debugging (qua máy tính)" to "USB debugging (via computer)",
    "Vào Bootloader" to "Enter Bootloader",
    "Vào Recovery" to "Enter Recovery",
    "Vào Tùy chọn nhà phát triển > Gỡ lỗi qua Wi-Fi > Ghép nối bằng mã." to
        "Open Developer options > Wireless debugging > Pair device with pairing code.",
    "Vẫn chạy" to "Still running",
    "Xem CPU, RAM, pin, kernel, SELinux và xuất báo cáo" to
        "See CPU, RAM, battery, kernel, SELinux and export a report",
    "Xác nhận lệnh nguy hiểm" to "Confirm dangerous commands",
    "Xác nhận thao tác nguồn" to "Confirm power action",
    "Xóa" to "Delete",
    "Xóa dữ liệu" to "Clear data",
    "Xóa dữ liệu %" to "Clear data of %",
    "Xóa dữ liệu ứng dụng" to "Clear app data",
    "Xóa log" to "Clear log",
    "hệ thống trên máy." to "system data on the device.",
    "khởi động lại" to "restart",
    "vào Bootloader" to "enter Bootloader",
    "vào Recovery" to "enter Recovery",
    "Áp dụng" to "Apply",
    "Đang chạy" to "Running",
    "Đang chuẩn bị hệ thống" to "Preparing the system",
    "Đang cài…" to "Installing…",
    "Đang cấp quyền..." to "Granting permission...",
    "Đang dùng pin" to "On battery",
    "Đang khởi chạy Nyshix..." to "Starting Nyshix...",
    "Đang kiểm tra kết nối và tiến trình daemon" to
        "Checking the connection and the daemon process",
    "Đang kết nối" to "Connecting",
    "Đang sạc" to "Charging",
    "Đang thu hồi..." to "Revoking...",
    "Điều khiển nguồn" to "Power control",
    "Điều khiển nguồn nâng cao" to "Advanced power control",
    "Đã bật thông báo" to "Notifications are on",
    "Đã bật thông báo tìm cổng mDNS. Mở Tùy chọn nhà phát triển > Ghép nối bằng mã." to
        "mDNS port discovery is on. Open Developer options > Pair with code.",
    "Đã cài (phiên bản %)" to "Installed (version %)",
    "Đã cấp" to "Granted",
    "Đã cấp (%)" to "Granted (%)",
    "Đã cấp phép" to "Permission granted",
    "Đã cấp quyền Shizuku" to "Shizuku permission granted",
    "Đã gửi lệnh %." to "Sent command %.",
    "Đã gửi lệnh đặt DPI %." to "Sent the command to set DPI to %.",
    "Đã gửi lệnh đặt lại mật độ." to "Sent the command to reset the density.",
    "Đã kết nối & Server đang hoạt động" to "Connected & server running",
    "Đã nhận thông tin ghép nối" to "Pairing info received",
    "Đã sao chép báo cáo chẩn đoán thiết bị" to "Device diagnostics report copied",
    "Đã sao chép lệnh ADB" to "ADB command copied",
    "Đã sao chép nội dung console" to "Console content copied",
    "Đã thu hồi" to "Revoked",
    "Đã thu hồi quyền Shizuku" to "Shizuku permission revoked",
    "Đã tắt tối ưu hoá pin" to "Battery optimisation is off",
    "Đã đặt lại AppOps cho %" to "AppOps reset for %",
    "Đóng" to "Close",
    "Đóng băng" to "Freeze",
    "Đóng băng %" to "Freeze %",
    "Đặt lại" to "Reset",
    "Đặt lại AppOps thất bại (mã %)" to "AppOps reset failed (code %)",
    "Để sau" to "Later",
    "Đồng bộ bảng màu theo hình nền thiết bị" to "Match the palette to the device wallpaper",
    "Đổi" to "Change",
    "Ứng dụng" to "Apps",
    "Ứng dụng hệ thống" to "System apps",
    "Ứng dụng người dùng" to "User apps",
    "Bảng màu Material 3 Expressive đang hoạt động" to
        "Material 3 Expressive palette active",
    "Cài lại" to "Reinstall",
    "Chưa bật" to "Off",
    "Chưa kết nối được tới server Shizuku. Hãy mở Nyshix và kiểm tra Server." to
        "Not connected to the Shizuku server yet. Open Nyshix and check the Server.",
    "Giữ dịch vụ nền hoạt động ổn định" to "Keep background services running reliably",
    "Hiện tiến trình ghép nối và trạng thái server" to "Show pairing progress and server status",
    "Không gửi được phản hồi quyền tới server. Vui lòng thử lại." to
        "Could not send the permission decision to the server. Please try again.",
    "Không hạn chế" to "Unrestricted",
    "Miễn tối ưu hoá để hệ thống không dừng Nyshix" to
        "Exempt Nyshix so Android does not kill it in the background",
    "Mới" to "New",
    "Tùy biến ngôn ngữ, màu sắc và chế độ sáng tối" to
        "Customize language, colors and theme mode",
    "Đang chờ kết nối với server Shizuku…" to "Waiting for connection to the Shizuku server…",
    "Đang tối ưu" to "Optimized",
    "Đọc danh sách quyền Shizuku" to "Reading the Shizuku permission list",
)
