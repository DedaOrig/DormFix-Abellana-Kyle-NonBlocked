package dormfix_backend.service;

import com.cloudinary.Cloudinary;
import com.cloudinary.utils.ObjectUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Map;

@Service
public class CloudinaryService {
    private static final Logger log = LoggerFactory.getLogger(CloudinaryService.class);

    @Value("${cloudinary.cloud-name:}")
    private String cloudName;

    @Value("${cloudinary.api-key:}")
    private String apiKey;

    @Value("${cloudinary.api-secret:}")
    private String apiSecret;

    public boolean isConfigured() {
        return !cloudName.isBlank() && !apiKey.isBlank() && !apiSecret.isBlank();
    }

    public String upload(MultipartFile file) {
        if (!isConfigured()) {
            throw new IllegalArgumentException("Cloudinary credentials are not configured");
        }
        if (file.isEmpty()) {
            throw new IllegalArgumentException("The uploaded file is empty");
        }

        String contentType = file.getContentType();
        if (contentType == null || !contentType.startsWith("image/")) {
            throw new IllegalArgumentException("Only image files are allowed");
        }

        Cloudinary cloudinary = new Cloudinary(ObjectUtils.asMap(
                "cloud_name", cloudName,
                "api_key", apiKey,
                "api_secret", apiSecret,
                "secure", true
        ));

        try {
            Map<?, ?> result = cloudinary.uploader().upload(
                    file.getBytes(),
                    ObjectUtils.asMap(
                            "folder", "dormfix/maintenance",
                            "resource_type", "image"
                    )
            );
            Object url = result.get("secure_url");
            if (url == null) {
                throw new IllegalStateException("Cloudinary did not return an uploaded image URL");
            }
            return url.toString();
        } catch (IOException ex) {
            log.error("Failed to upload image to Cloudinary", ex);
            throw new IllegalStateException("Cloudinary upload failed", ex);
        }
    }
}
