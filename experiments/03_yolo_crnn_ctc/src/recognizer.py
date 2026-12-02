"""CRNN with a blank label at index 0 for CTC training."""

import torch
from torch import nn

from _ocr_training import PlateFeatures


class CRNN(nn.Module):
    def __init__(self, vocabulary_size, _visual_steps, _max_tokens):
        super().__init__()
        self.features = PlateFeatures()
        self.sequence = nn.LSTM(128, 128, num_layers=2, bidirectional=True, batch_first=True)
        self.classifier = nn.Linear(256, vocabulary_size)
        self.ctc = nn.CTCLoss(blank=0)

    def forward(self, images):
        sequence, _ = self.sequence(self.features(images))
        return self.classifier(sequence)

    def _ctc_loss(self, logits, tokens, lengths):
        log_probs = logits.float().log_softmax(dim=-1).transpose(0, 1)
        input_lengths = torch.full((logits.shape[0],), logits.shape[1], dtype=torch.long)
        return self.ctc(log_probs, tokens, input_lengths, lengths)

    def loss(self, images, tokens, lengths):
        return self._ctc_loss(self(images), tokens, lengths)

    def validation_step(self, images, tokens, lengths):
        logits = self(images)
        return self._ctc_loss(logits, tokens, lengths), logits.argmax(dim=-1)
