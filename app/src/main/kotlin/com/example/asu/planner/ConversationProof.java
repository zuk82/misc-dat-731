package com.example.asu.planner;

import com.example.asu.identity.RecipientAddress;

/** Local evidence from one snapshot. Never cache editor contents or a positive verdict. */
public final class ConversationProof {
    private final String recipient;
    private int titles;
    private boolean conflict;

    public ConversationProof(String recipient) {
        this.recipient = RecipientAddress.key(recipient);
    }

    public void header(String text, String description, boolean complete) {
        RecipientAddress.Evidence addresses = new RecipientAddress.Evidence();
        addresses.read(text);
        addresses.read(description);
        if (!complete || addresses.conflicts(recipient)) conflict = true;
        // Descriptions can veto a match. A mention inside arbitrary prose alone
        // must not promote a display name to a verified address.
        if (addresses.proves(recipient) && (recipient.equals(RecipientAddress.key(text)) ||
                recipient.equals(RecipientAddress.key(description)))) titles++;
    }

    public boolean matches(String expected, String observed, boolean complete) {
        return !conflict && titles == 1 && complete && !expected.trim().isEmpty() && expected.equals(observed);
    }
}
