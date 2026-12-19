# RouteWeave concept walkthrough

The concept video illustrates Sam's journey, using fictional schedules and seats.

## Scene 1: no full-length seat

A bus from Pune to Nagpur stops at Sambhajinagar. Seat 1 is only free on the first segment, and seat 2 is only free on the second segment. A traditional whole-trip search would report no availability. RouteWeave finds the two non-overlapping free segments, lets Sam move seats at Sambhajinagar, and keeps the journey on one vehicle.

## Scene 2: onward bus is full

Sam searches Sambhajinagar to Pune. RW101 has space until Ahilyanagar, but no seats for the later segment. RW202 leaves Ahilyanagar 30 minutes after RW101 arrives. RouteWeave suggests the connection and reserves both legs together.

## Scene 3: reserve safely

The selected seats are held for five minutes. If payment is not completed, the hold expires. If multiple passengers request the same seat segment, only one can hold it. The sample application simulates payment.

The video is a product concept rather than a recording of the current application. For an interactive walkthrough, start the application and try the two example buttons.
