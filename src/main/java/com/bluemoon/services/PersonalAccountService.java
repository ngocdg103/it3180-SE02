package com.bluemoon.services;

import com.bluemoon.models.*;

/** Proposed US-013 contract for Dev-3 implementation/ACK. Identity comes only from live session. */
public interface PersonalAccountService {
    PersonalAccountResult view();
    PersonalAccountResult updateName(long expectedVersion, String name);
    PersonalAccountResult changePassword(PasswordChangeForm form);
}
