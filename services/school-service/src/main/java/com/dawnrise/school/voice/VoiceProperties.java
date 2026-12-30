package com.dawnrise.school.voice;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.time.Duration;

/**
 * Settings of the hands-free voice mode. The model that reads unclear sentences runs on the school platform's own
 * servers: names of children can be on the screen, so an address on the public internet is refused at start-up.
 */
@ConfigurationProperties(prefix = "dawnrise.voice")
public class VoiceProperties implements InitializingBean {

    /** When a browser may listen if it turns speech into words on Google's or Apple's servers. */
    public enum OnlineSpeech {
        /** Never. */ OFF,
        /** Only after a tap, until the conversation ends. */ TAP,
        /** All the time, once the person has agreed. */ ALWAYS
    }

    private String modelUrl = "";
    private String model = "qwen2.5:7b";
    private Duration timeout = Duration.ofSeconds(8);
    private OnlineSpeech onlineSpeech = OnlineSpeech.TAP;
    private int requestsPerMinute = 30;
    private int concurrentRequests = 4;

    @Override
    public void afterPropertiesSet() {
        if (hasModel()) {
            requireOwnNetwork(modelUrl);
        }
        if (requestsPerMinute < 1 || concurrentRequests < 1) {
            throw new IllegalStateException("dawnrise.voice limits must be at least 1");
        }
    }

    public boolean hasModel() {
        return modelUrl != null && !modelUrl.isBlank();
    }

    static void requireOwnNetwork(String url) {
        String host;
        try {
            host = URI.create(url.trim()).getHost();
        } catch (IllegalArgumentException exception) {
            host = null;
        }
        if (host == null) {
            throw new IllegalStateException("dawnrise.voice.model-url is not a valid address");
        }
        // A name without a dot is a neighbouring container and need not exist yet when this service starts.
        if (!host.contains(".") && !host.contains(":")) {
            return;
        }
        try {
            for (InetAddress address : InetAddress.getAllByName(host)) {
                if (!address.isLoopbackAddress() && !address.isSiteLocalAddress() && !isUniqueLocal(address)) {
                    throw new IllegalStateException(
                            "dawnrise.voice.model-url must be on your own network: pupils' names may be sent to it");
                }
            }
        } catch (UnknownHostException exception) {
            throw new IllegalStateException("dawnrise.voice.model-url could not be found", exception);
        }
    }

    private static boolean isUniqueLocal(InetAddress address) {
        byte[] bytes = address.getAddress();
        return bytes.length == 16 && (bytes[0] & 0xfe) == 0xfc;
    }

    public String getModelUrl() {
        return modelUrl;
    }

    public void setModelUrl(String modelUrl) {
        this.modelUrl = modelUrl;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public Duration getTimeout() {
        return timeout;
    }

    public void setTimeout(Duration timeout) {
        this.timeout = timeout;
    }

    public OnlineSpeech getOnlineSpeech() {
        return onlineSpeech;
    }

    public void setOnlineSpeech(OnlineSpeech onlineSpeech) {
        this.onlineSpeech = onlineSpeech;
    }

    public int getRequestsPerMinute() {
        return requestsPerMinute;
    }

    public void setRequestsPerMinute(int requestsPerMinute) {
        this.requestsPerMinute = requestsPerMinute;
    }

    public int getConcurrentRequests() {
        return concurrentRequests;
    }

    public void setConcurrentRequests(int concurrentRequests) {
        this.concurrentRequests = concurrentRequests;
    }
}
