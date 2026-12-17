package com.gallantrealm.myworld.model;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.gallantrealm.myworld.client.model.ClientModel;
import com.gallantrealm.myworld.client.renderer.IRenderer;
import com.gallantrealm.myworld.communication.DataInputStreamX;
import com.gallantrealm.myworld.communication.DataOutputStreamX;

/**
 * Represents a 3D mesh shape defined by a 1D array of vertex points forming triangles.
 */
public class WWMesh extends WWObject {
	static final long serialVersionUID = 1L;

	private WWVector[] meshPoints;
	private WWVector[][] sideMeshPoints;

	public WWMesh() {
		super();
	}

	public WWMesh(float sizeX, float sizeY, float sizeZ) {
		super(sizeX, sizeY, sizeZ);
	}

	@Override
	public WWMesh clone() {
		WWMesh clone = (WWMesh) super.clone();
		if (meshPoints != null) {
			clone.meshPoints = new WWVector[meshPoints.length];
			for (int i = 0; i < meshPoints.length; i++) {
				if (meshPoints[i] != null) {
					clone.meshPoints[i] = meshPoints[i].clone();
				}
			}
		}
		if (sideMeshPoints != null) {
			clone.sideMeshPoints = new WWVector[sideMeshPoints.length][];
			for (int s = 0; s < sideMeshPoints.length; s++) {
				if (sideMeshPoints[s] != null) {
					clone.sideMeshPoints[s] = new WWVector[sideMeshPoints[s].length];
					for (int i = 0; i < sideMeshPoints[s].length; i++) {
						if (sideMeshPoints[s][i] != null) {
							clone.sideMeshPoints[s][i] = sideMeshPoints[s][i].clone();
						}
					}
				}
			}
		}
		return clone;
	}

	public final WWVector[] getMeshPoints() {
		return meshPoints;
	}

	public final void setMeshPoints(WWVector[] meshPoints) {
		this.meshPoints = meshPoints;
		updateRendering();
	}

	public final WWVector[][] getSideMeshPointsArray() {
		return sideMeshPoints;
	}

	public final void setSideMeshPointsArray(WWVector[][] sideMeshPoints) {
		this.sideMeshPoints = sideMeshPoints;
		updateRendering();
	}

	public final WWVector[] getSideMeshPoints(int side) {
		if (sideMeshPoints != null && side >= 0 && side < sideMeshPoints.length) {
			return sideMeshPoints[side];
		}
		return null;
	}

	public final void setSideMeshPoints(int side, WWVector[] points) {
		if (sideMeshPoints == null) {
			sideMeshPoints = new WWVector[NSIDES][];
		}
		if (side >= 0 && side < sideMeshPoints.length) {
			sideMeshPoints[side] = points;
			updateRendering();
		}
	}

	public final WWVector getMeshPoint(int index) {
		if (meshPoints != null && index >= 0 && index < meshPoints.length) {
			return meshPoints[index];
		}
		return null;
	}

	public final void setMeshPoint(int index, float x, float y, float z) {
		if (meshPoints != null && index >= 0 && index < meshPoints.length) {
			if (meshPoints[index] == null) {
				meshPoints[index] = new WWVector(x, y, z);
			} else {
				meshPoints[index].set(x, y, z);
			}
			updateRendering();
		}
	}

	public final void setMeshPoint(int index, WWVector point) {
		if (point != null) {
			setMeshPoint(index, point.x, point.y, point.z);
		}
	}

	public void loadMeshFromGLB(String fileUrl) {
		loadMeshFromGLB(fileUrl, null);
	}

	public void loadMeshFromGLB(String fileUrl, String meshName) {
		System.out.println(">WWMesh.loadMeshFromGLB " + fileUrl + ", "+ meshName);
		if (fileUrl == null || fileUrl.trim().isEmpty()) {
			return;
		}
		InputStream is = null;
		try {
			if (ClientModel.getClientModel() != null) {
				if (!fileUrl.contains(".")) {
					fileUrl += ".glb";
				}
				is = ClientModel.getClientModel().loadFile(fileUrl, false);
			}
			if (is == null) {
				String fname = fileUrl;
				if (!fname.contains(".")) {
					fname += ".glb";
				}
				File file = new File(fname);
				if (file.exists()) {
					is = new FileInputStream(file);
				}
			}
		} catch (Exception e) {
			e.printStackTrace();
		}
		if (is == null) {
			System.out.println("<WWMesh.loadMeshFromGLB: Failed to load " + fileUrl);
			return;
		}
		System.out.println("Loaded " + fileUrl + ".  Now parsing..");

		try {
			ByteArrayOutputStream baos = new ByteArrayOutputStream();
			byte[] buffer = new byte[8192];
			int bytesRead;
			while ((bytesRead = is.read(buffer)) != -1) {
				baos.write(buffer, 0, bytesRead);
			}
			is.close();
			byte[] glbData = baos.toByteArray();

			if (glbData.length < 12) {
				System.out.println("<WWMesh.loadMeshFromGLB: File length < 12");
				return;
			}

			ByteBuffer bb = ByteBuffer.wrap(glbData).order(ByteOrder.LITTLE_ENDIAN);
			int magic = bb.getInt();
			if (magic != 0x46546C67) { // "glTF"
				System.out.println("<WWMesh.loadMeshFromGLB: Magic not found");
				return;
			}
			bb.getInt(); // version
			bb.getInt(); // length

			byte[] jsonBytes = null;
			byte[] binBytes = null;

			while (bb.hasRemaining() && bb.remaining() >= 8) {
				int chunkLength = bb.getInt();
				int chunkType = bb.getInt();
				if (chunkLength < 0 || chunkLength > bb.remaining()) {
					break;
				}
				byte[] chunkData = new byte[chunkLength];
				bb.get(chunkData);

				if (chunkType == 0x4E4F534A) { // "JSON"
					jsonBytes = chunkData;
				} else if (chunkType == 0x004E4942) { // "BIN\0"
					binBytes = chunkData;
				}
			}

			if (jsonBytes == null) {
				System.out.println("<WWMesh.loadMeshFromGLB: No jsonBytes");
				return;
			}
			if (binBytes == null) {
				System.out.println("<WWMesh.loadMeshFromGLB: No binBytes");
				return;
			}

			String jsonString = new String(jsonBytes, StandardCharsets.UTF_8);
			System.out.println(jsonString);
			Object parsedJson = new SimpleJson(jsonString).parse();
			if (!(parsedJson instanceof Map)) {
				System.out.println("<WWMesh.loadMeshFromGLB: JSON parsing failed");
				return;
			}
			@SuppressWarnings("unchecked")
			Map<String, Object> jsonRoot = (Map<String, Object>) parsedJson;

			List<Map<String, Object>> meshes = getList(jsonRoot, "meshes");
			if (meshes == null || meshes.isEmpty()) {
				System.out.println("<WWMesh.loadMeshFromGLB: No meshes found");
				return;
			}

			Map<String, Object> targetMesh = null;
			if (meshName != null && !meshName.trim().isEmpty()) {
				for (Map<String, Object> m : meshes) {
					if (m != null && meshName.equals(getString(m, "name", null))) {
						targetMesh = m;
						System.out.println("Found the mesh named "+meshName+" in the file");
						break;
					}
				}
			} else {
				targetMesh = meshes.get(0);
				System.out.println("Using the one and only mesh in the glb file");
			}

			if (targetMesh == null) {
				System.out.println("<WWMesh.loadMeshFromGLB: Named mesh does not exist in file");
				return;
			}

			List<Map<String, Object>> primitives = getList(targetMesh, "primitives");
			if (primitives == null || primitives.isEmpty()) {
				System.out.println("<WWMesh.loadMeshFromGLB: Named mesh has no primitives");
				return;
			}

			List<Map<String, Object>> accessors = getList(jsonRoot, "accessors");
			List<Map<String, Object>> bufferViews = getList(jsonRoot, "bufferViews");
			List<Map<String, Object>> materials = getList(jsonRoot, "materials");
			if (accessors == null || bufferViews == null) {
				System.out.println("<WWMesh.loadMeshFromGLB: json doesnt have accessors or bufferViews");
				return;
			}

			ByteBuffer binBuffer = ByteBuffer.wrap(binBytes).order(ByteOrder.LITTLE_ENDIAN);
			List<WWVector> allMeshPoints = new ArrayList<>();

			float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE;
			float minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
			float minZ = Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;

			sideMeshPoints = new WWVector[NSIDES][];
			int validPrimCount = 0;

			for (Map<String, Object> primitive : primitives) {
				if (primitive == null) {
					continue;
				}

				if (validPrimCount >= 14) {
					break;
				}

				int mode = getInt(primitive, "mode", 4);
				if (mode != 4) {
					System.out.println("<WWMesh.loadMeshFromGLB: Primitive mode is not 4 (TRIANGLES)");
					continue;
				}

				Map<String, Object> attributes = getMap(primitive, "attributes");
				if (attributes == null || !attributes.containsKey("POSITION")) {
					System.out.println("<WWMesh.loadMeshFromGLB: Mesh does not have POSITION attribute");
					continue;
				}

				int positionAccessorIndex = getInt(attributes, "POSITION", -1);
				if (positionAccessorIndex < 0 || positionAccessorIndex >= accessors.size()) {
					System.out.println("<WWMesh.loadMeshFromGLB: Invalid POSITION accessor index");
					continue;
				}

				Map<String, Object> accessor = accessors.get(positionAccessorIndex);
				int bufferViewIndex = getInt(accessor, "bufferView", 0);
				int accessorByteOffset = getInt(accessor, "byteOffset", 0);
				int componentType = getInt(accessor, "componentType", 5126); // 5126 = FLOAT
				int count = getInt(accessor, "count", 0);
				String type = getString(accessor, "type", "VEC3");

				if (bufferViewIndex < 0 || bufferViewIndex >= bufferViews.size() || count <= 0) {
					System.out.println("<WWMesh.loadMeshFromGLB: Invalid bufferViewIndex or count <= 0");
					continue;
				}

				Map<String, Object> bufferView = bufferViews.get(bufferViewIndex);
				int bufferViewByteOffset = getInt(bufferView, "byteOffset", 0);
				int byteStride = getInt(bufferView, "byteStride", 0);

				int numComponents = "VEC2".equals(type) ? 2 : ("VEC4".equals(type) ? 4 : 3);
				int componentSize = (componentType == 5122 || componentType == 5123) ? 2 : 4;
				int elementByteSize = numComponents * componentSize;
				int stride = (byteStride > 0) ? byteStride : elementByteSize;
				int startOffset = bufferViewByteOffset + accessorByteOffset;

				WWVector[] vertices = new WWVector[count];

				for (int i = 0; i < count; i++) {
					int pos = startOffset + i * stride;
					if (pos + elementByteSize > binBytes.length) {
						break;
					}
					binBuffer.position(pos);
					float vx = 0, vy = 0, vz = 0;
					if (componentType == 5126) { // FLOAT
						vx = binBuffer.getFloat();
						vy = binBuffer.getFloat();
						if (numComponents >= 3) {
							vz = binBuffer.getFloat();
						}
					} else if (componentType == 5122) { // SHORT
						vx = binBuffer.getShort();
						vy = binBuffer.getShort();
						if (numComponents >= 3) {
							vz = binBuffer.getShort();
						}
					} else if (componentType == 5123) { // UNSIGNED_SHORT
						vx = binBuffer.getShort() & 0xFFFF;
						vy = binBuffer.getShort() & 0xFFFF;
						if (numComponents >= 3) {
							vz = binBuffer.getShort() & 0xFFFF;
						}
					}
					float wx = vx;
					float wy = -vz;
					float wz = vy;
					vertices[i] = new WWVector(wx, wy, wz);

					if (wx < minX) minX = wx;
					if (wx > maxX) maxX = wx;
					if (wy < minY) minY = wy;
					if (wy > maxY) maxY = wy;
					if (wz < minZ) minZ = wz;
					if (wz > maxZ) maxZ = wz;
				}

				List<WWVector> primMeshPoints = new ArrayList<>();

				int indicesAccessorIndex = getInt(primitive, "indices", -1);
				if (indicesAccessorIndex >= 0 && indicesAccessorIndex < accessors.size()) {
					Map<String, Object> indicesAccessor = accessors.get(indicesAccessorIndex);
					int indicesBufferViewIndex = getInt(indicesAccessor, "bufferView", 0);
					int indicesAccessorByteOffset = getInt(indicesAccessor, "byteOffset", 0);
					int indicesComponentType = getInt(indicesAccessor, "componentType", 5123); // 5123 = UNSIGNED_SHORT default
					int indicesCount = getInt(indicesAccessor, "count", 0);

					if (indicesBufferViewIndex < bufferViews.size() && indicesCount > 0) {
						Map<String, Object> indicesBufferView = bufferViews.get(indicesBufferViewIndex);
						int indicesBufferViewByteOffset = getInt(indicesBufferView, "byteOffset", 0);
						int indicesByteStride = getInt(indicesBufferView, "byteStride", 0);

						int indicesComponentSize = (indicesComponentType == 5121) ? 1 : ((indicesComponentType == 5125) ? 4 : 2);
						int indicesStride = (indicesByteStride > 0) ? indicesByteStride : indicesComponentSize;
						int indicesStartOffset = indicesBufferViewByteOffset + indicesAccessorByteOffset;

						for (int i = 0; i < indicesCount; i++) {
							int pos = indicesStartOffset + i * indicesStride;
							if (pos + indicesComponentSize > binBytes.length) {
								break;
							}
							binBuffer.position(pos);
							int indexVal;
							if (indicesComponentType == 5121) { // UNSIGNED_BYTE
								indexVal = binBuffer.get() & 0xFF;
							} else if (indicesComponentType == 5125) { // UNSIGNED_INT
								indexVal = binBuffer.getInt();
							} else { // 5122 or 5123 (SHORT or UNSIGNED_SHORT)
								indexVal = binBuffer.getShort() & 0xFFFF;
							}
							if (indexVal >= 0 && indexVal < vertices.length && vertices[indexVal] != null) {
								primMeshPoints.add(vertices[indexVal]);
							} else {
								primMeshPoints.add(new WWVector());
							}
						}
					} else {
						for (WWVector v : vertices) {
							if (v != null) {
								primMeshPoints.add(v);
							}
						}
					}
				} else {
					for (WWVector v : vertices) {
						if (v != null) {
							primMeshPoints.add(v);
						}
					}
				}

				int side = SIDE_TOP + validPrimCount;
				sideMeshPoints[side] = primMeshPoints.toArray(new WWVector[0]);
				allMeshPoints.addAll(primMeshPoints);

				int materialIndex = getInt(primitive, "material", -1);
				if (materials != null && materialIndex >= 0 && materialIndex < materials.size()) {
					Map<String, Object> material = materials.get(materialIndex);
					if (material != null) {
						Map<String, Object> pbr = getMap(material, "pbrMetallicRoughness");
						List<Object> baseColorFactor = null;
						if (pbr != null) {
							baseColorFactor = getObjectList(pbr, "baseColorFactor");
						}
						if (baseColorFactor == null) {
							baseColorFactor = getObjectList(material, "baseColorFactor");
						}
						if (baseColorFactor != null && baseColorFactor.size() >= 3) {
							float r = ((Number) baseColorFactor.get(0)).floatValue();
							float g = ((Number) baseColorFactor.get(1)).floatValue();
							float b = ((Number) baseColorFactor.get(2)).floatValue();
							setColor(side, new WWColor(r, g, b));
							if (baseColorFactor.size() >= 4) {
								float alpha = ((Number) baseColorFactor.get(3)).floatValue();
								setTransparency(side, 1.0f - alpha);
							}
						}

						Object roughnessObj = null;
						if (pbr != null) {
							roughnessObj = pbr.get("roughnessFactor");
						}
						if (roughnessObj == null) {
							roughnessObj = material.get("roughnessFactor");
						}
						if (roughnessObj instanceof Number) {
							float roughness = ((Number) roughnessObj).floatValue();
							setShininess(side, 1.0f - roughness);
						}

						List<Object> emissiveFactor = getObjectList(material, "emissiveFactor");
						if (emissiveFactor != null && emissiveFactor.size() >= 3) {
							float er = ((Number) emissiveFactor.get(0)).floatValue();
							float eg = ((Number) emissiveFactor.get(1)).floatValue();
							float eb = ((Number) emissiveFactor.get(2)).floatValue();
							if (er > 0.0f || eg > 0.0f || eb > 0.0f) {
								setFullBright(side, true);
							}
						}

						String alphaMode = getString(material, "alphaMode", null);
						if ("OPAQUE".equalsIgnoreCase(alphaMode)) {
							setTransparency(side, 0.0f);
						}
					}
				}

				validPrimCount++;
			}

			if (!allMeshPoints.isEmpty()) {
				float centerX = (minX + maxX) / 2.0f;
				float centerY = (minY + maxY) / 2.0f;
				float centerZ = (minZ + maxZ) / 2.0f;

				Set<WWVector> uniquePoints = Collections.newSetFromMap(new IdentityHashMap<>());
				uniquePoints.addAll(allMeshPoints);

				for (WWVector pt : uniquePoints) {
					if (pt != null) {
						pt.x -= centerX;
						pt.y -= centerY;
						pt.z -= centerZ;
					}
				}

				if (maxX >= minX && maxY >= minY && maxZ >= minZ) {
					setSize(maxX - minX, maxY - minY, maxZ - minZ);
				}

				setMeshPoints(allMeshPoints.toArray(new WWVector[0]));
			}

		} catch (Exception e) {
			e.printStackTrace();
		}
		System.out.println("<WWMesh.loadMeshFromGLB");
	}

	@SuppressWarnings("unchecked")
	private static List<Object> getObjectList(Map<String, Object> map, String key) {
		if (map == null) return null;
		Object val = map.get(key);
		if (val instanceof List) return (List<Object>) val;
		return null;
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> getList(Map<String, Object> map, String key) {
		if (map == null) return null;
		Object val = map.get(key);
		if (val instanceof List) return (List<Map<String, Object>>) val;
		return null;
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> getMap(Map<String, Object> map, String key) {
		if (map == null) return null;
		Object val = map.get(key);
		if (val instanceof Map) return (Map<String, Object>) val;
		return null;
	}

	private static int getInt(Map<String, Object> map, String key, int defaultValue) {
		if (map == null) return defaultValue;
		Object val = map.get(key);
		if (val instanceof Number) return ((Number) val).intValue();
		return defaultValue;
	}

	private static String getString(Map<String, Object> map, String key, String defaultValue) {
		if (map == null) return defaultValue;
		Object val = map.get(key);
		if (val instanceof String) return (String) val;
		return defaultValue;
	}

	private static class SimpleJson {
		private final String src;
		private int pos;

		SimpleJson(String src) {
			this.src = src;
			this.pos = 0;
		}

		Object parse() {
			skipWhitespace();
			if (pos >= src.length()) return null;
			char c = src.charAt(pos);
			if (c == '{') return parseObject();
			if (c == '[') return parseArray();
			if (c == '"') return parseString();
			if (c == 't' || c == 'f') return parseBoolean();
			if (c == 'n') { pos += 4; return null; }
			return parseNumber();
		}

		private Map<String, Object> parseObject() {
			Map<String, Object> map = new HashMap<>();
			pos++; // skip '{'
			skipWhitespace();
			if (pos < src.length() && src.charAt(pos) == '}') { pos++; return map; }
			while (pos < src.length()) {
				skipWhitespace();
				String key = parseString();
				skipWhitespace();
				if (pos < src.length() && src.charAt(pos) == ':') pos++;
				Object value = parse();
				map.put(key, value);
				skipWhitespace();
				if (pos < src.length() && src.charAt(pos) == ',') { pos++; continue; }
				if (pos < src.length() && src.charAt(pos) == '}') { pos++; break; }
			}
			return map;
		}

		private List<Object> parseArray() {
			List<Object> list = new ArrayList<>();
			pos++; // skip '['
			skipWhitespace();
			if (pos < src.length() && src.charAt(pos) == ']') { pos++; return list; }
			while (pos < src.length()) {
				Object item = parse();
				list.add(item);
				skipWhitespace();
				if (pos < src.length() && src.charAt(pos) == ',') { pos++; continue; }
				if (pos < src.length() && src.charAt(pos) == ']') { pos++; break; }
			}
			return list;
		}

		private String parseString() {
			pos++; // skip opening '"'
			StringBuilder sb = new StringBuilder();
			while (pos < src.length()) {
				char c = src.charAt(pos++);
				if (c == '"') break;
				if (c == '\\' && pos < src.length()) {
					c = src.charAt(pos++);
					if (c == 'n') sb.append('\n');
					else if (c == 't') sb.append('\t');
					else sb.append(c);
				} else {
					sb.append(c);
				}
			}
			return sb.toString();
		}

		private Boolean parseBoolean() {
			if (src.startsWith("true", pos)) { pos += 4; return Boolean.TRUE; }
			if (src.startsWith("false", pos)) { pos += 5; return Boolean.FALSE; }
			return Boolean.FALSE;
		}

		private Number parseNumber() {
			int start = pos;
			if (pos < src.length() && (src.charAt(pos) == '-' || src.charAt(pos) == '+')) pos++;
			while (pos < src.length() && (Character.isDigit(src.charAt(pos)) || src.charAt(pos) == '.' || src.charAt(pos) == 'e' || src.charAt(pos) == 'E')) {
				pos++;
			}
			String numStr = src.substring(start, pos);
			try {
				if (numStr.contains(".") || numStr.contains("e") || numStr.contains("E")) {
					return Double.parseDouble(numStr);
				}
				return Long.parseLong(numStr);
			} catch (NumberFormatException e) {
				return 0;
			}
		}

		private void skipWhitespace() {
			while (pos < src.length() && Character.isWhitespace(src.charAt(pos))) pos++;
		}
	}

	@Override
	public void send(DataOutputStreamX os) throws IOException {
		super.send(os);
		if (meshPoints != null) {
			os.writeInt(meshPoints.length);
			for (int i = 0; i < meshPoints.length; i++) {
				WWVector pt = meshPoints[i];
				if (pt != null) {
					os.writeFloat(pt.x);
					os.writeFloat(pt.y);
					os.writeFloat(pt.z);
				} else {
					os.writeFloat(0.0f);
					os.writeFloat(0.0f);
					os.writeFloat(0.0f);
				}
			}
		} else {
			os.writeInt(0);
		}
		if (sideMeshPoints != null) {
			os.writeInt(sideMeshPoints.length);
			for (int s = 0; s < sideMeshPoints.length; s++) {
				WWVector[] spts = sideMeshPoints[s];
				if (spts != null) {
					os.writeInt(spts.length);
					for (int i = 0; i < spts.length; i++) {
						WWVector pt = spts[i];
						if (pt != null) {
							os.writeFloat(pt.x);
							os.writeFloat(pt.y);
							os.writeFloat(pt.z);
						} else {
							os.writeFloat(0.0f);
							os.writeFloat(0.0f);
							os.writeFloat(0.0f);
						}
					}
				} else {
					os.writeInt(0);
				}
			}
		} else {
			os.writeInt(0);
		}
	}

	@Override
	public void receive(DataInputStreamX is) throws IOException {
		super.receive(is);
		int length = is.readInt();
		meshPoints = new WWVector[length];
		for (int i = 0; i < length; i++) {
			float px = is.readFloat();
			float py = is.readFloat();
			float pz = is.readFloat();
			meshPoints[i] = new WWVector(px, py, pz);
		}
		if (is.available() > 0) {
			int sideLen = is.readInt();
			if (sideLen > 0) {
				sideMeshPoints = new WWVector[sideLen][];
				for (int s = 0; s < sideLen; s++) {
					int slen = is.readInt();
					if (slen > 0) {
						sideMeshPoints[s] = new WWVector[slen];
						for (int i = 0; i < slen; i++) {
							float px = is.readFloat();
							float py = is.readFloat();
							float pz = is.readFloat();
							sideMeshPoints[s][i] = new WWVector(px, py, pz);
						}
					}
				}
			}
		}
	}

	@Override
	public void createRendering(IRenderer renderer, long worldTime) {
		rendering = renderer.createMeshRendering(this, worldTime);
	}

	@Override
	public void getPenetration(WWVector point, WWVector position, WWQuaternion rotation, long worldTime, WWVector tempPoint, WWVector penetrationVector) {
		// Anti-transform
		tempPoint.x = point.x;
		tempPoint.y = point.y;
		tempPoint.z = point.z;
		antiTransform(tempPoint, position, rotation, worldTime);

		// Get possible penetration in each dimension
		float penetrationX = size.x / 2.0f - Math.abs(tempPoint.x);
		float penetrationY = size.y / 2.0f - Math.abs(tempPoint.y);
		float penetrationZ = size.z / 2.0f - Math.abs(tempPoint.z);

		if (penetrationX < 0 || penetrationY < 0 || penetrationZ < 0) {
			penetrationVector.zero();
			return;
		}

		if (penetrationX < penetrationY && penetrationX < penetrationZ) {
			if (tempPoint.x > 0) {
				penetrationVector.set(-penetrationX, 0, 0);
			} else {
				penetrationVector.set(penetrationX, 0, 0);
			}
		} else if (penetrationY < penetrationX && penetrationY < penetrationZ) {
			if (tempPoint.y > 0) {
				penetrationVector.set(0, -penetrationY, 0);
			} else {
				penetrationVector.set(0, penetrationY, 0);
			}
		} else {
			if (tempPoint.z > 0) {
				penetrationVector.set(0, 0, -penetrationZ);
			} else {
				penetrationVector.set(0, 0, penetrationZ);
			}
		}

		rotate(penetrationVector, rotation);
	}
}
