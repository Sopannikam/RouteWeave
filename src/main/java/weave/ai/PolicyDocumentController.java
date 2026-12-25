package weave.ai;

import java.io.IOException;
import java.security.Principal;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/operator/documents")
public class PolicyDocumentController {
    private final PolicyDocuments documents;
    public PolicyDocumentController(PolicyDocuments documents) { this.documents=documents; }

    @PostMapping(consumes="multipart/form-data")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public PolicyDocuments.Status upload(Principal user,@RequestParam("file") MultipartFile file) throws IOException {
        if(file.getSize()>2_000_000) throw new IllegalArgumentException("Document exceeds 2 MB");
        return documents.submit(user.getName(),file.getOriginalFilename(),file.getContentType(),file.getBytes());
    }

    @GetMapping("/{id}")
    public PolicyDocuments.Status status(Principal user,@PathVariable UUID id) {
        return documents.status(user.getName(),id);
    }
}
