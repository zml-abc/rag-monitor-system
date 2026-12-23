package com.ragmonitor.wecom.archive;

import com.fasterxml.jackson.databind.JsonNode;
import com.ragmonitor.config.WeComArchiveSettings;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/** 调用现有 backend-python（自动表单生成）FastAPI 的 HTTP 客户端。 */
@Component
public class WeComFormApiClient {
    private final RestClient rest;

    public WeComFormApiClient(WeComArchiveSettings settings) {
        this.rest = RestClient.builder().baseUrl(settings.formApiBaseUrl()).build();
    }

    public record UploadResult(String path, String name) {
    }

    public UploadResult upload(Path file, String filename) {
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        FileSystemResource resource = new FileSystemResource(file) {
            @Override
            public String getFilename() {
                return filename;
            }
        };
        body.add("file", resource);
        JsonNode response = rest.post().uri("/api/upload")
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(body)
                .retrieve()
                .body(JsonNode.class);
        if (response == null) throw new IllegalStateException("自动表单上传接口返回空响应");
        String path = response.path("path").asText("");
        if (path.isBlank()) {
            throw new IllegalStateException("自动表单上传接口未返回 path：" + response);
        }
        return new UploadResult(path, response.path("name").asText(filename));
    }

    public String startParse(String uploadPath) {
        JsonNode response = rest.post().uri("/api/jobs/parse")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("path", uploadPath))
                .retrieve()
                .body(JsonNode.class);
        String jobId = response == null ? "" : response.path("job_id").asText("");
        if (jobId.isBlank()) {
            throw new IllegalStateException("自动表单解析接口未返回 job_id：" + response);
        }
        return jobId;
    }

    public JsonNode jobStatus(String jobId) {
        JsonNode response = rest.get().uri("/api/jobs/{jobId}", jobId).retrieve().body(JsonNode.class);
        if (response == null) throw new IllegalStateException("自动表单解析任务状态为空 jobId=" + jobId);
        return response;
    }

    public void renameTask(String taskId, String name) {
        if (taskId == null || taskId.isBlank() || name == null || name.isBlank()) return;
        rest.post().uri("/api/tasks/rename")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("task_id", taskId, "name", name))
                .retrieve()
                .toBodilessEntity();
    }

    public JsonNode getTask(String taskId) {
        if (taskId == null || taskId.isBlank()) {
            throw new IllegalStateException("自动表单任务 id 为空");
        }
        JsonNode response = rest.get().uri("/api/tasks/{taskId}", taskId).retrieve().body(JsonNode.class);
        if (response == null) throw new IllegalStateException("自动表单任务详情为空 taskId=" + taskId);
        return response;
    }

    public JsonNode listTasks() {
        JsonNode response = rest.get().uri("/api/tasks").retrieve().body(JsonNode.class);
        if (response == null) throw new IllegalStateException("自动表单任务列表返回空响应");
        return response;
    }

    public JsonNode saveParams(String taskId, Map<String, String> params) {
        return saveParams(taskId, params, null);
    }

    public JsonNode saveParams(String taskId, Map<String, String> params,
                               Map<String, Map<String, String>> fileParams) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("task_id", taskId);
        body.put("params", params == null ? Map.of() : params);
        if (fileParams != null && !fileParams.isEmpty()) body.put("file_params", fileParams);
        JsonNode response = rest.post().uri("/api/tasks/params")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(JsonNode.class);
        if (response == null) throw new IllegalStateException("保存自动表单参数返回空响应 taskId=" + taskId);
        return response;
    }

    /** 用当前参数（已有参数 + 群内补充）同步调用生成接口，返回 generated[]。 */
    public JsonNode generate(String path, String taskId, Map<String, String> params) {
        return generate(path, taskId, params, null, null);
    }

    /** 按文件分别生成时传 file（文件1 / file1 / 来源文件名均可）和已保存的文件级参数。 */
    public JsonNode generate(String path, String taskId, Map<String, String> params,
                             Map<String, Map<String, String>> fileParams, String file) {
        if (path == null || path.isBlank()) throw new IllegalStateException("自动表单文件路径为空");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("path", path);
        if (taskId != null && !taskId.isBlank()) body.put("task_id", taskId);
        if (params != null) body.putAll(params);
        if (fileParams != null && !fileParams.isEmpty()) body.put("file_params", fileParams);
        if (file != null && !file.isBlank()) body.put("file", file);
        JsonNode response = rest.post().uri("/api/generate")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(JsonNode.class);
        if (response == null || !response.path("generated").isArray()) {
            throw new IllegalStateException("自动表单生成接口未返回 generated：" + response);
        }
        return response;
    }
}
