package com.agenda_api.rotation;

import com.agenda_api.rotation.RotationService.QueueItem;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/rotation")
public class RotationController {

    private final RotationService service;

    public RotationController(RotationService service) {
        this.service = service;
    }

    /** Fila do rodízio: ordem, contadores e quem é o próximo. Dono e gerente. */
    @GetMapping
    public List<QueueItem> queue() {
        return service.queue();
    }
}
