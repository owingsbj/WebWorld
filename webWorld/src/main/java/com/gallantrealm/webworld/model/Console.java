package com.gallantrealm.webworld.model;

import com.gallantrealm.myworld.client.model.ClientModel;

import java.io.Serializable;

public class Console implements Serializable {
	private static final long serialVersionUID = 1L;
	
	public static void log(String message) {
		ClientModel.getClientModel().log(message);
	}
	
	public static void debug(String message) {
		if (ClientModel.getClientModel().isShowDebugLogging()) {
			log("DEBUG: "+message);
		}
	}
	
	public static void info(String message) {
		log("INFO: "+message);
	}
	
	public static void warn(String message) {
		log("WARNING: "+message);
	}
	
	public static void error(String message) {
		log("ERROR: "+message);
	}
	
	public static void assertt(boolean condition, String message) {
		if (condition) {
			if (ClientModel.getClientModel().isShowDebugLogging()) {
				log("ASSERT: "+message);
			}
		}
	}

}
