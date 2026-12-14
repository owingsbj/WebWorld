package com.gallantrealm.myworld.model;

import java.io.IOException;

import com.gallantrealm.myworld.client.renderer.IRenderer;
import com.gallantrealm.myworld.communication.DataInputStreamX;
import com.gallantrealm.myworld.communication.DataOutputStreamX;

/**
 * Represents a box with a mesh on each side. The points of the mesh can be moved in x,y,z dimensions for very odd
 * shapes.
 */
public class WWSculpty extends WWSimpleShape {
	static final long serialVersionUID = 1L;

	public boolean noXPenetration;
	public boolean noYPenetration;
	public boolean noZPenetration;
	public String sculptyTexture = "sculptedsphere";
	public boolean closed = true;
	public boolean smooth;

	public WWSculpty() {
		super();
	}

	public WWSculpty(float sizeX, float sizeY, float sizeZ) {
		super(sizeX, sizeY, sizeZ);
	}

	public final void setSculptyTexture(String sculptyTexture) {
		this.sculptyTexture = sculptyTexture;
	}

	public final String getSculptyTexture() {
		return sculptyTexture;
	}

	public final void setClosed(boolean closed) {
		this.closed = closed;
	}

	public final boolean isClosed() {
		return closed;
	}

	public final void setSmooth(boolean smooth) {
		this.smooth = smooth;
	}

	public final boolean isSmooth() {
		return smooth;
	}

	@Override
	public void send(DataOutputStreamX os) throws IOException {
		os.writeBoolean(noXPenetration);
		os.writeBoolean(noYPenetration);
		os.writeBoolean(noZPenetration);
		os.writeString(sculptyTexture);
		os.writeBoolean(closed);
		os.writeBoolean(smooth);
		super.send(os);
	}

	@Override
	public void receive(DataInputStreamX is) throws IOException {
		noXPenetration = is.readBoolean();
		noYPenetration = is.readBoolean();
		noZPenetration = is.readBoolean();
		sculptyTexture = is.readString();
		closed = is.readBoolean();
		smooth = is.readBoolean();
		super.receive(is);
	}

	@Override
	public void createRendering(IRenderer renderer, long worldTime) {
		rendering = renderer.createSculptyRendering(this, worldTime);
	}

	@Override
	protected boolean isLocalEdgePointActive(WWVector localPoint) {
		return WWBox.isBoxEdgePointActive(this, localPoint);
	}

	@Override
	public boolean getSupportPoint(WWVector localDir, WWVector out) {
		return WWBox.getBoxSupportPoint(this, localDir, out);
	}

	@Override
	protected boolean hasHollowInterior() {
		return hollow > 0.0f && size.x > 0.0f && size.y > 0.0f && size.z > 0.0f;
	}

	@Override
	protected boolean getHollowInnerWallDirection(WWVector localPoint, WWVector out) {
		return WWBox.getBoxHollowInnerWallDirection(this, localPoint, out);
	}

	@Override
	protected WWVector[] createExtraOverlapPoints() {
		return WWBox.createBoxExtraOverlapPoints(this);
	}

	@Override
	public void getPenetration(WWVector point, WWVector position, WWQuaternion rotation, long worldTime, WWVector tempPoint, WWVector penetration) {
		WWBox.getBoxPenetration(this, point, position, rotation, worldTime, tempPoint, penetration, noXPenetration, noYPenetration, noZPenetration);
	}

	@Override
	public float getVolume() {
		if (!hasShapeModifiers()) {
			return super.getVolume();
		}
		WWBox.ensureBoxMassProperties(this);
		return cachedVolume;
	}

	@Override
	public void getCenterOfMass(WWVector centerOfMass) {
		if (!hasShapeModifiers()) {
			centerOfMass.zero();
			return;
		}
		WWBox.ensureBoxMassProperties(this);
		centerOfMass.set(cachedComX, cachedComY, cachedComZ);
	}

	@Override
	public void getUnitMomentOfInertia(WWVector unitMomentOfInertia) {
		if (!hasShapeModifiers()) {
			super.getUnitMomentOfInertia(unitMomentOfInertia);
			return;
		}
		WWBox.ensureBoxMassProperties(this);
		unitMomentOfInertia.set(cachedUnitIx, cachedUnitIy, cachedUnitIz);
	}

	@Override
	public float getProjectedArea(WWVector localDir) {
		return WWBox.getBoxProjectedArea(this, localDir);
	}

	@Override
	public float getSubmergedProperties(WWVector localUp, float hMin, float hMax, WWVector outCenterOfBuoyancy) {
		return WWBox.getBoxSubmergedProperties(this, localUp, hMin, hMax, outCenterOfBuoyancy);
	}
}
