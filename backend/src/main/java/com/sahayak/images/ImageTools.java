package com.sahayak.images;

import com.sahayak.activity.ActivityService;
import com.sahayak.attachments.AttachmentService;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

/**
 * Image-generation tool handed to the LLM — one instance per request, bound
 * to the current user. The result is stored as a normal attachment, so the
 * returned id plugs straight into postImageToLinkedIn and survives for
 * scheduled posts.
 */
public class ImageTools {

    private final ImageGenerationService imageGeneration;
    private final AttachmentService attachments;
    private final ActivityService activity;
    private final Long userId;

    public ImageTools(ImageGenerationService imageGeneration,
                      AttachmentService attachments,
                      ActivityService activity,
                      Long userId) {
        this.imageGeneration = imageGeneration;
        this.attachments = attachments;
        this.activity = activity;
        this.userId = userId;
    }

    @Tool(description = """
            Generate an image from a text description (Gemini image model). \
            The image is saved as an attachment; the result gives you its id and a \
            markdown line — include that markdown line VERBATIM in your reply so the \
            user actually sees the picture. The attachment id also works with \
            postImageToLinkedIn, including inside scheduled-task instructions.""")
    public String generateImage(
            @ToolParam(description = "Detailed description of the image to create, including style if the user gave one")
            String prompt) {
        try {
            ImageGenerationService.GeneratedImage image = imageGeneration.generate(userId, prompt);
            String ext = image.mime().contains("jpeg") ? "jpg" : "png";
            var ref = attachments.storeGenerated(userId, "generated-" + System.currentTimeMillis() + "." + ext,
                    image.mime(), image.bytes());
            activity.record(userId, "image", "Generated an image");
            return "Image generated and saved as attachment id #" + ref.id() + ". "
                    + "Show it to the user by including this exact markdown line in your reply:\n"
                    + "![Generated image](/api/attachments/" + ref.id() + ")";
        } catch (Exception e) {
            return "ERROR: could not generate the image: " + e.getMessage();
        }
    }
}
