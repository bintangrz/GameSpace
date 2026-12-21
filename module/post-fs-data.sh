#!/system/bin/sh
# GameSpace System - dijalankan saat boot oleh KernelSU/Magisk.
# KernelSU/Magisk sudah mengatur permission file modul otomatis; ini hanya pengaman.

if command -v set_perm_recursive >/dev/null 2>&1; then
    set_perm_recursive /system/priv-app/GameSpace 0 0 0755 0644
    set_perm_recursive /system/etc/permissions 0 0 0755 0644
fi

exit 0
