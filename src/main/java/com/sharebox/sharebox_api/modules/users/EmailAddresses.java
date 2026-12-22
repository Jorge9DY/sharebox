package com.sharebox.sharebox_api.modules.users;

import java.util.Locale;

/** "Ana@x.com" y "ana@x.com" son la misma cuenta: los emails se guardan y se buscan siempre en minúsculas. */
public final class EmailAddresses {

    private EmailAddresses() {
    }

    public static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
