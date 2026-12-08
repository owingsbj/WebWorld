package com.gallantrealm.myworld.client.model;

import com.gallantrealm.myworld.android.AndroidClientModel;
import com.gallantrealm.myworld.model.WWBox;
import com.gallantrealm.myworld.model.WWUser;
import com.gallantrealm.myworld.model.WWWorld;
import org.junit.Assert;
import org.junit.Test;

public class ClientModelTest {

    private static final float EPSILON = 0.1f;

    @Test
    public void testFirstPersonCameraTiltAndPan() {
        AndroidClientModel clientModel = new AndroidClientModel();
        WWWorld world = new WWWorld();
        clientModel.setWorld(world);

        WWUser user = new WWUser();
        clientModel.userId = world.addUser(user);

        WWBox avatar = new WWBox();
        int avatarId = world.addObject(avatar);
        user.setAvatarId(avatarId);

        // Set to first person viewpoint (viewpoint 1)
        clientModel.setViewpoint(1);
        Assert.assertEquals(1, clientModel.getViewpoint());

        // Set avatar rotation: Pitch = 20 degrees (tilt up)
        avatar.setRotation(20.0f, 0.0f, 0.0f);

        clientModel.positionCamera(1000);

        // Camera tilt should reflect the avatar's pitch (+20 degrees)
        Assert.assertEquals(20.0f, clientModel.getAbsoluteCameraTilt(), EPSILON);

        // Set avatar rotation: Yaw = 90 degrees (facing East) and Pitch = 20 degrees
        avatar.setRotation(20.0f, 0.0f, 90.0f);

        clientModel.positionCamera(2000);

        Assert.assertEquals(-90.0f, clientModel.getAbsoluteCameraPan(), EPSILON);
        Assert.assertEquals(20.0f, clientModel.getAbsoluteCameraTilt(), EPSILON);
    }
}
