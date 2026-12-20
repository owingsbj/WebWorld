package com.gallantrealm.myworld.android;


import com.gallantrealm.myworld.client.model.ClientModel;

public class Pause2Action extends PauseAction {

	@Override
	public String getName() {
		if (ClientModel.getClientModel().paused) {
			return "     Paused";
		} else {
			return "";
		}
	}

}
