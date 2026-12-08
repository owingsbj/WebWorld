package com.gallantrealm.myworld.client.model;

import com.gallantrealm.myworld.android.AndroidClientModel;
import com.gallantrealm.myworld.model.WWBox;
import com.gallantrealm.myworld.model.WWQuaternion;
import com.gallantrealm.myworld.model.WWUser;
import com.gallantrealm.myworld.model.WWWorld;
import org.junit.Assert;
import org.junit.Test;

public class ClientModelTest {

    private static final float EPSILON = 0.1f;

    @Test
    public void testFirstPersonCameraWithGrandchildFocusObject() {
        AndroidClientModel clientModel = new AndroidClientModel();
        WWWorld world = new WWWorld();
        clientModel.setWorld(world);

        WWUser user = new WWUser();
        clientModel.userId = world.addUser(user);

        WWBox avatar = new WWBox();
        avatar.setName("avatar");
        int avatarId = world.addObject(avatar);
        user.setAvatarId(avatarId);

        WWBox head = new WWBox();
        head.setName("head");
        int headId = world.addObject(head);
        head.parentId = avatarId;
        avatar.addChild(head);

        WWBox focus = new WWBox();
        focus.setName("focus");
        int focusId = world.addObject(focus);
        focus.parentId = headId;
        head.addChild(focus);

        clientModel.setViewpoint(1);

        WWQuaternion rot = new WWQuaternion().spin(90.0f, 0, 0, 1).spin(20.0f, 1, 0, 0);
        avatar.setRotation(rot);

        clientModel.positionCamera(2000);

        System.out.println("Result Pan: " + clientModel.getAbsoluteCameraPan());
        System.out.println("Result Tilt: " + clientModel.getAbsoluteCameraTilt());

        Assert.assertEquals(20.0f, clientModel.getAbsoluteCameraTilt(), EPSILON);
    }
}
