package com.s4apps.leadmanager.espo;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import org.json.JSONObject;

public class LinkedInAction {
    private static final DateTimeFormatter ESPO_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private String id;
    private String name;
    private String actionType;
    private String uniqueId;
    private String description;
    private String leadId;
    private LocalDateTime actionDateTime;

    public LinkedInAction() {
    }

    public LinkedInAction(String actionType, String uniqueId, String description, String leadId) {
        this.actionType = actionType;
        this.uniqueId = uniqueId;
        this.description = description;
        this.leadId = leadId;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getActionType() {
        return actionType;
    }

    public String getName() {
        return name;
    }

    public void setActionType(String actionType) {
        this.actionType = actionType;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getUniqueId() {
        return uniqueId;
    }

    public void setUniqueId(String uniqueId) {
        this.uniqueId = uniqueId;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getLeadId() {
        return leadId;
    }

    public void setLeadId(String leadId) {
        this.leadId = leadId;
    }

    public LocalDateTime getActionDateTime() {
        return actionDateTime;
    }

    public void setActionDateTime(LocalDateTime actionDateTime) {
        this.actionDateTime = actionDateTime;
    }

    public JSONObject toJson() {
        JSONObject json = new JSONObject();
        if (actionType != null) {
            json.put("actionType", actionType);
        }
        if (name != null) {
            json.put("name", name);
        }
        if (uniqueId != null) {
            json.put("uniqueId", uniqueId);
        }
        if (description != null) {
            json.put("description", description);
        }
        if (leadId != null) {
            json.put("leadId", leadId);
        }
        if (actionDateTime != null) {
            json.put("actionDateTime", actionDateTime.format(ESPO_DATE_FORMAT));
        }
        return json;
    }

    public static LinkedInAction fromJson(JSONObject json) {
        LinkedInAction action = new LinkedInAction();
        action.setId(json.optString("id", null));
        action.setName(json.optString("name", null));
        action.setActionType(json.optString("actionType", null));
        action.setUniqueId(json.optString("uniqueId", null));
        action.setDescription(json.optString("description", null));
        action.setLeadId(json.optString("leadId", null));
        String actionDateTimeStr = json.optString("actionDateTime", null);
        if (actionDateTimeStr != null && !actionDateTimeStr.isEmpty()) {
            action.setActionDateTime(LocalDateTime.parse(actionDateTimeStr, ESPO_DATE_FORMAT));
        }
        return action;
    }

    @Override
    public String toString() {
        return "LinkedInAction{" +
                "id='" + id + '\'' +
                ", name='" + name + '\'' +
                ", actionType='" + actionType + '\'' +
                ", uniqueId='" + uniqueId + '\'' +
                ", description='" + description + '\'' +
                ", leadId='" + leadId + '\'' +
                ", actionDateTime=" + actionDateTime +
                '}';
    }
}
