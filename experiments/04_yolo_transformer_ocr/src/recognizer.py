"""Compact Transformer encoder-decoder for OCR on license-plate crops."""

import torch
from torch import nn
from torch.nn import functional as F

from _ocr_training import PlateFeatures


class TransformerOCR(nn.Module):
    def __init__(self, vocabulary_size, visual_steps, max_tokens):
        super().__init__()
        dimensions = 128
        self.features = PlateFeatures()
        self.image_positions = nn.Parameter(torch.zeros(1, visual_steps, dimensions))
        self.text_positions = nn.Parameter(torch.zeros(1, max_tokens, dimensions))
        self.embedding = nn.Embedding(vocabulary_size, dimensions, padding_idx=0)
        self.transformer = nn.Transformer(
            d_model=dimensions, nhead=4, num_encoder_layers=2, num_decoder_layers=2,
            dim_feedforward=256, dropout=0.1, batch_first=True,
        )
        self.classifier = nn.Linear(dimensions, vocabulary_size)

    def _encode(self, images):
        visual = self.features(images)
        return self.transformer.encoder(visual + self.image_positions[:, :visual.shape[1]])

    def _decode(self, memory, tokens):
        text = self.embedding(tokens) + self.text_positions[:, :tokens.shape[1]]
        causal = torch.ones((tokens.shape[1], tokens.shape[1]), dtype=torch.bool, device=tokens.device).triu(1)
        sequence = self.transformer.decoder(text, memory, tgt_mask=causal, tgt_key_padding_mask=tokens.eq(0))
        return self.classifier(sequence)

    def forward(self, images, tokens):
        return self._decode(self._encode(images), tokens)

    def _token_loss(self, memory, tokens):
        logits = self._decode(memory, tokens[:, :-1])
        return F.cross_entropy(logits.transpose(1, 2), tokens[:, 1:], ignore_index=0)

    def loss(self, images, tokens, _lengths):
        return self._token_loss(self._encode(images), tokens)

    def validation_step(self, images, tokens, _lengths):
        memory = self._encode(images)
        loss = self._token_loss(memory, tokens)

        # Decode from the start token and use the end token to close each plate.
        generated = torch.ones((len(images), 1), dtype=torch.long, device=images.device)
        finished = torch.zeros(len(images), dtype=torch.bool, device=images.device)
        for _ in range(self.text_positions.shape[1] - 1):
            scores = self._decode(memory, generated)[:, -1, 2:]
            next_token = (scores.argmax(dim=-1) + 2).masked_fill(finished, 2)
            generated = torch.cat((generated, next_token[:, None]), dim=1)
            finished |= next_token.eq(2)
            if finished.all():
                break
        return loss, generated[:, 1:]
