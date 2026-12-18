package com.intellij.openapi.projectRoots;

import java.util.Comparator;
import org.jdom.Element;

public interface SdkTypeId {
    String getName();
    String getVersionString(Sdk sdk);
    void saveAdditionalData(SdkAdditionalData data, Element element);
    SdkAdditionalData loadAdditionalData(Sdk sdk, Element element);
    default boolean isLocalSdk(Sdk sdk) { return sdk.getHomeDirectory() != null && sdk.getHomeDirectory().isInLocalFileSystem(); }
    default Comparator<Sdk> versionComparator() { return Comparator.comparing(Sdk::getVersionString, versionStringComparator()); }
    default Comparator<String> versionStringComparator() { return Comparator.nullsFirst(Comparator.naturalOrder()); }
    default boolean allowWslSdkForLocalProject() { return false; }
}
