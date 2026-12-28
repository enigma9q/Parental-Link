package com.enigma.familylinklite.services;

import static org.junit.Assert.*;
import org.junit.Test;

public class ParentPolicyTest {
    private static final long NOW = 1000000;
    private boolean guest(String type) {
        return ParentPolicy.accepts("phone","phone",type,true,false,NOW,NOW,0);
    }
    @Test public void secondaryCanSupervise() {
        for (String cmd : new String[]{"lock_screen","enable_use","chat","hello","usage","block_app"})
            assertTrue(cmd,guest(cmd));
    }
    @Test public void secondaryCannotAdminister() {
        for (String cmd : new String[]{"invite_parent","revoke_parent","set_child_pin","otp_generate",
                "remove_parental_link","set_parent_password","authorize_second_parent","future_command"})
            assertFalse(cmd,guest(cmd));
    }
    @Test public void activationOnlyWhilePendingAndUnexpired() {
        assertTrue(ParentPolicy.accepts("a","a","activate_parent",true,true,NOW,NOW,NOW+1));
        assertFalse(ParentPolicy.accepts("a","a","activate_parent",true,true,NOW,NOW,NOW));
        assertFalse(ParentPolicy.accepts("a","a","usage",true,true,NOW,NOW,NOW+1));
    }
    @Test public void senderMustMatchAuthenticatedChannel() {
        assertFalse(ParentPolicy.accepts("owner","guest","invite_parent",false,false,NOW,NOW,0));
        assertFalse(ParentPolicy.accepts("guest","owner","hello",true,false,NOW,NOW,0));
        assertFalse(ParentPolicy.accepts("","","hello",false,false,NOW,NOW,0));
    }
    @Test public void primaryCanManageAccess() {
        assertTrue(ParentPolicy.accepts("a","a","revoke_parent",false,false,NOW,NOW,0));
        assertTrue(ParentPolicy.accepts("a","a","invite_parent",false,false,NOW,NOW,0));
    }
    @Test public void rejectStaleAndFutureCommands() {
        assertFalse(ParentPolicy.accepts("a","a","hello",true,false,NOW-120001,NOW,0));
        assertFalse(ParentPolicy.accepts("a","a","hello",true,false,NOW+120001,NOW,0));
    }
}
