package fleet.rpc;

/**
 * Identity key for a local backend registration. The host does not implement the SDK wire
 * signature, codec, or client stub contract.
 */
public interface RemoteApiDescriptor<T extends RemoteApi<?>> {}
